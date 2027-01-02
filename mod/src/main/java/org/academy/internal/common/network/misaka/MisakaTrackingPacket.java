package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.misaka.api.common.network.packet.Clientbound;
import java.util.UUID;

public final class MisakaTrackingPacket implements Clientbound {
    public static final StreamCodec<ByteBuf, MisakaTrackingPacket> CODEC = StreamCodec.of(
            MisakaTrackingPacket::encode, MisakaTrackingPacket::decode);

    public final boolean tracking;
    public final UUID session;
    public final ResourceLocation dimension;
    public final UUID entityUuid;
    public final int entityId;
    public final long generation;
    public final long sequence;

    public MisakaTrackingPacket(boolean tracking, UUID session, ResourceLocation dimension, UUID entityUuid,
                                int entityId, long generation, long sequence) {
        this.tracking = tracking;
        this.session = session;
        this.dimension = dimension;
        this.entityUuid = entityUuid;
        this.entityId = entityId;
        this.generation = generation;
        this.sequence = sequence;
    }

    private static void encode(ByteBuf buffer, MisakaTrackingPacket packet) {
        buffer.writeBoolean(packet.tracking);
        writeUuid(buffer, packet.session);
        ResourceLocation.STREAM_CODEC.encode(buffer, packet.dimension);
        writeUuid(buffer, packet.entityUuid);
        ByteBufCodecs.VAR_INT.encode(buffer, packet.entityId);
        ByteBufCodecs.VAR_LONG.encode(buffer, packet.generation);
        ByteBufCodecs.VAR_LONG.encode(buffer, packet.sequence);
    }

    private static MisakaTrackingPacket decode(ByteBuf buffer) {
        return new MisakaTrackingPacket(buffer.readBoolean(), readUuid(buffer), ResourceLocation.STREAM_CODEC.decode(buffer),
                readUuid(buffer), ByteBufCodecs.VAR_INT.decode(buffer), ByteBufCodecs.VAR_LONG.decode(buffer),
                ByteBufCodecs.VAR_LONG.decode(buffer));
    }

    private static void writeUuid(ByteBuf buffer, UUID value) {
        buffer.writeLong(value.getMostSignificantBits());
        buffer.writeLong(value.getLeastSignificantBits());
    }

    private static UUID readUuid(ByteBuf buffer) {
        return new UUID(buffer.readLong(), buffer.readLong());
    }
}
