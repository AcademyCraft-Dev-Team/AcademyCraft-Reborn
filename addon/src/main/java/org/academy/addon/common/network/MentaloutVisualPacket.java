package org.academy.addon.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.network.AcademyStreamCodecs;
import org.misaka.api.common.network.packet.Clientbound;
import java.util.Objects;

public record MentaloutVisualPacket(
        ResourceLocation dimension,
        Kind kind,
        int actorEntityId,
        int targetEntityId,
        Vec3 position,
        boolean active,
        int durationTicks
) implements Clientbound {
    private static final Kind[] KINDS = Kind.values();
    public static final StreamCodec<ByteBuf, MentaloutVisualPacket> CODEC = StreamCodec.of((buffer, packet) -> {
        ResourceLocation.STREAM_CODEC.encode(buffer, packet.dimension);
        buffer.writeByte(packet.kind.ordinal());
        ByteBufCodecs.VAR_INT.encode(buffer, packet.actorEntityId);
        ByteBufCodecs.VAR_INT.encode(buffer, packet.targetEntityId);
        AcademyStreamCodecs.VEC3.encode(buffer, packet.position);
        buffer.writeBoolean(packet.active);
        ByteBufCodecs.VAR_INT.encode(buffer, packet.durationTicks);
    }, buffer -> {
        var dimension = ResourceLocation.STREAM_CODEC.decode(buffer);
        int kind = buffer.readUnsignedByte();
        if (kind >= KINDS.length) throw new IllegalArgumentException("Invalid Mentalout visual effect kind");
        return new MentaloutVisualPacket(dimension, KINDS[kind], ByteBufCodecs.VAR_INT.decode(buffer),
                ByteBufCodecs.VAR_INT.decode(buffer), AcademyStreamCodecs.VEC3.decode(buffer), buffer.readBoolean(),
                ByteBufCodecs.VAR_INT.decode(buffer));
    });

    public MentaloutVisualPacket {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(kind, "kind");
        if (actorEntityId < -1 || targetEntityId < -1) throw new IllegalArgumentException("Invalid visual entity ID");
        if (position == null || invalidCoordinate(position.x) || invalidCoordinate(position.y)
                || invalidCoordinate(position.z)) throw new IllegalArgumentException("Invalid visual position");
        durationTicks = Math.clamp(durationTicks, 1, 240);
    }

    private static boolean invalidCoordinate(double value) {
        return !Double.isFinite(value) || Math.abs(value) > 30_000_000.0;
    }

    public enum Kind {REMOTE_PULSE, COMMAND_PING, PAIN_BLOCK, MIND_DESTRUCTION, STAR_SHATTER}
}
