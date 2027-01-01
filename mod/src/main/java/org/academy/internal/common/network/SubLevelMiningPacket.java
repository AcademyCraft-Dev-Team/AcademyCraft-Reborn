package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.network.OrderedPlayerInput;
import org.academy.api.common.structure.StructureInteractionController;
import org.academy.internal.common.sublevel.SubLevelEnhancementBootstrap;
import org.academy.internal.common.sublevel.SubLevelId;
import org.academy.internal.common.sublevel.SubLevelServer;
import org.academy.internal.common.util.ServerHost;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;

import java.util.Objects;
import java.util.UUID;

public final class SubLevelMiningPacket implements Serverbound, OrderedPlayerInput {
    public static final StreamCodec<ByteBuf, SubLevelMiningPacket> CODEC = new StreamCodec<>() {
        @Override
        public SubLevelMiningPacket decode(ByteBuf input) {
            int action = input.readUnsignedByte();
            long requestId = input.readLong();
            var id = new SubLevelId(new UUID(input.readLong(), input.readLong()));
            var local = new BlockPos(input.readInt(), input.readInt(), input.readInt());
            int face = input.readUnsignedByte();
            var point = new Vec3(input.readDouble(), input.readDouble(), input.readDouble());
            int hand = input.readUnsignedByte();
            boolean inside = input.readBoolean();
            var version = SubLevelViewVersion.read(input);
            if (action >= Action.values().length || face >= Direction.values().length || hand != 0
                    || requestId <= 0 || !Double.isFinite(point.x) || !Double.isFinite(point.y)
                    || !Double.isFinite(point.z) || input.isReadable()) {
                throw new IllegalArgumentException("Invalid SubLevel mining payload");
            }
            return new SubLevelMiningPacket(Action.values()[action], requestId, id, local,
                    Direction.values()[face], point, hand == 0 ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND,
                    inside, version);
        }

        @Override
        public void encode(ByteBuf output, SubLevelMiningPacket packet) {
            output.writeByte(packet.action.ordinal());
            output.writeLong(packet.requestId);
            output.writeLong(packet.id.value().getMostSignificantBits());
            output.writeLong(packet.id.value().getLeastSignificantBits());
            output.writeInt(packet.local.getX());
            output.writeInt(packet.local.getY());
            output.writeInt(packet.local.getZ());
            output.writeByte(packet.face.ordinal());
            output.writeDouble(packet.point.x);
            output.writeDouble(packet.point.y);
            output.writeDouble(packet.point.z);
            output.writeByte(packet.hand == InteractionHand.MAIN_HAND ? 0 : 1);
            output.writeBoolean(packet.inside);
            packet.version.write(output);
        }
    };
    private static boolean initialized;
    private final Action action;
    private final long requestId;
    private final SubLevelId id;
    private final BlockPos local;
    private final Direction face;
    private final Vec3 point;
    private final InteractionHand hand;
    private final boolean inside;
    private final SubLevelViewVersion version;
    public SubLevelMiningPacket(Action action, long requestId, SubLevelId id, BlockPos local, Direction face,
                                Vec3 point, InteractionHand hand, boolean inside, SubLevelViewVersion version) {
        this.version = version;
        this.action = Objects.requireNonNull(action, "action");
        this.id = Objects.requireNonNull(id, "id");
        this.local = Objects.requireNonNull(local, "local").immutable();
        this.face = Objects.requireNonNull(face, "face");
        this.point = Objects.requireNonNull(point, "point");
        this.hand = Objects.requireNonNull(hand, "hand");
        if (requestId <= 0) throw new IllegalArgumentException("requestId must be positive");
        this.requestId = requestId;
        this.inside = inside;
    }

    public static void send(SubLevelMiningPacket packet) {
        MisakaNetworkClient.send(packet);
    }

    public static synchronized void initServer() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public SubLevelViewVersion version() {
        return version;
    }

    public Action action() {
        return action;
    }

    public long requestId() {
        return requestId;
    }

    public SubLevelId id() {
        return id;
    }

    public BlockPos local() {
        return local;
    }

    public Direction face() {
        return face;
    }

    public Vec3 point() {
        return point;
    }

    public InteractionHand hand() {
        return hand;
    }

    public boolean inside() {
        return inside;
    }

    public enum Action {START, CONTINUE, ABORT}

    public static final class Server {
        @SubscribePacket
        public static void handle(SubLevelMiningPacket packet, ServerReceiveContext received) {
            ServerPlayer player = received.player();
            if (player == null || player.isSpectator()) return;
            if (ServerHost.isOffServerThread(player.level())) return;
            var observation = packet.action == Action.ABORT ? null : packet.version.observation(
                    player, packet.id, packet.local, packet.face, packet.point, packet.inside);
            var action = observation == null ? StructureInteractionController.MiningAction.ABORT
                    : packet.action == Action.START ? StructureInteractionController.MiningAction.START
                    : StructureInteractionController.MiningAction.CONTINUE;
            var receipt = SubLevelEnhancementBootstrap.INTERACTIONS.mine(player,
                    new StructureInteractionController.MiningRequest(packet.requestId(), action, observation));
            SubLevelServer.publishMining(player, player.getUUID(), receipt);
        }
    }
}
