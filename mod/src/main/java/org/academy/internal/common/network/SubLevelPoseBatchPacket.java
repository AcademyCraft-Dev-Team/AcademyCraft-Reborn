package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructurePose;
import org.academy.internal.client.sublevel.SubLevelClientState;
import org.academy.internal.common.sublevel.SubLevelId;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Clientbound;
import java.util.*;

public final class SubLevelPoseBatchPacket implements Clientbound {
    public static final int MAX_ENTRIES = 256;
    public static final StreamCodec<ByteBuf, SubLevelPoseBatchPacket> CODEC = new StreamCodec<>() {
        @Override
        public SubLevelPoseBatchPacket decode(ByteBuf input) {
            var dimension = ResourceLocation.STREAM_CODEC.decode(input);
            int count = input.readUnsignedShort();
            if (count < 1 || count > MAX_ENTRIES) throw new IllegalArgumentException("Invalid pose batch size");
            var entries = new ArrayList<Entry>(count);
            for (int i = 0; i < count; i++) {
                var id = new SubLevelId(new UUID(input.readLong(), input.readLong()));
                var pose = new StructurePose(new Vec3(input.readDouble(), input.readDouble(), input.readDouble()),
                        input.readDouble(), input.readDouble(), input.readDouble(), input.readDouble());
                entries.add(new Entry(id, pose, input.readBoolean()));
            }
            if (input.isReadable()) throw new IllegalArgumentException("Unexpected pose batch payload");
            return new SubLevelPoseBatchPacket(dimension, entries);
        }

        @Override
        public void encode(ByteBuf output, SubLevelPoseBatchPacket packet) {
            ResourceLocation.STREAM_CODEC.encode(output, packet.dimension);
            output.writeShort(packet.entries.size());
            for (var entry : packet.entries) {
                output.writeLong(entry.id().value().getMostSignificantBits());
                output.writeLong(entry.id().value().getLeastSignificantBits());
                var pose = entry.pose();
                output.writeDouble(pose.worldOrigin().x);
                output.writeDouble(pose.worldOrigin().y);
                output.writeDouble(pose.worldOrigin().z);
                output.writeDouble(pose.rotationX());
                output.writeDouble(pose.rotationY());
                output.writeDouble(pose.rotationZ());
                output.writeDouble(pose.rotationW());
                output.writeBoolean(entry.teleport());
            }
        }
    };
    private static boolean initialized;
    private final ResourceLocation dimension;
    private final List<Entry> entries;
    public SubLevelPoseBatchPacket(ResourceLocation dimension, List<Entry> entries) {
        this.dimension = Objects.requireNonNull(dimension, "dimension");
        this.entries = List.copyOf(entries);
        if (this.entries.isEmpty() || this.entries.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid pose batch size");
        }
        if (this.entries.size() > 1) {
            var ids = HashSet.<SubLevelId>newHashSet(this.entries.size());
            for (var entry : this.entries) {
                if (!ids.add(entry.id())) throw new IllegalArgumentException("Duplicate pose batch entry");
            }
        }
    }

    public static void send(ServerPlayer recipient, List<Entry> entries) {
        for (int start = 0; start < entries.size(); start += MAX_ENTRIES) {
            MisakaNetworkServer.send(recipient, new SubLevelPoseBatchPacket(recipient.level().dimension().location(),
                    entries.subList(start, Math.min(entries.size(), start + MAX_ENTRIES))));
        }
    }

    public static synchronized void initClient() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
    }

    public ResourceLocation dimension() {
        return dimension;
    }

    public List<Entry> entries() {
        return entries;
    }

    public record Entry(SubLevelId id, StructurePose pose, boolean teleport) {
        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(pose, "pose");
        }

        public Entry(SubLevelId id, StructurePose pose) {
            this(id, pose, false);
        }
    }

    public static final class Client {
        @SubscribePacket
        public static void handle(SubLevelPoseBatchPacket packet) {
            SubLevelClientState.acceptPoses(packet);
        }
    }
}
