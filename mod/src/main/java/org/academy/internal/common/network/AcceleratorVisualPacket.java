package org.academy.internal.common.network;

import org.academy.api.common.network.AcademyStreamCodecs;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.Objects;

@PacketTarget(ThreadType.CLIENT)
public final class AcceleratorVisualPacket extends Packet<ClientPacketListener, AcceleratorVisualPacket> {
    public enum Kind { VECTOR_ACCEL_BURST, KINETIC_THROW_LIFT, ABYSS_SEPARATE_LOCK, ABYSS_SEPARATE_FINISH }

    private static final Kind[] KINDS = Kind.values();
    public static final StreamCodec<ByteBuf, AcceleratorVisualPacket> CODEC = StreamCodec.of((buffer, packet) -> {
        ResourceLocation.STREAM_CODEC.encode(buffer, packet.dimension);
        buffer.writeByte(packet.kind.ordinal());
        ByteBufCodecs.VAR_INT.encode(buffer, packet.actorEntityId);
        ByteBufCodecs.VAR_INT.encode(buffer, packet.targetEntityId);
        AcademyStreamCodecs.VEC3.encode(buffer, packet.origin);
        AcademyStreamCodecs.VEC3.encode(buffer, packet.direction);
        buffer.writeFloat(packet.scale);
        ByteBufCodecs.VAR_INT.encode(buffer, packet.durationTicks);
    }, buffer -> {
        var dimension = ResourceLocation.STREAM_CODEC.decode(buffer);
        int kind = buffer.readUnsignedByte();
        if (kind >= KINDS.length) throw new IllegalArgumentException("Invalid Accelerator visual effect kind");
        return new AcceleratorVisualPacket(dimension, KINDS[kind], ByteBufCodecs.VAR_INT.decode(buffer),
                ByteBufCodecs.VAR_INT.decode(buffer), AcademyStreamCodecs.VEC3.decode(buffer), AcademyStreamCodecs.VEC3.decode(buffer),
                buffer.readFloat(), ByteBufCodecs.VAR_INT.decode(buffer));
    });

    public final ResourceLocation dimension;
    public final Kind kind;
    public final int actorEntityId;
    public final int targetEntityId;
    public final Vec3 origin;
    public final Vec3 direction;
    public final float scale;
    public final int durationTicks;

    public AcceleratorVisualPacket(ResourceLocation dimension, Kind kind, int actorEntityId, int targetEntityId,
                                   Vec3 origin, Vec3 direction, float scale, int durationTicks) {
        this.dimension = Objects.requireNonNull(dimension, "dimension");
        this.kind = Objects.requireNonNull(kind, "kind");
        if (actorEntityId < -1 || targetEntityId < -1) throw new IllegalArgumentException("Invalid visual entity ID");
        if (origin == null || invalidCoordinate(origin.x) || invalidCoordinate(origin.y)
                || invalidCoordinate(origin.z)) throw new IllegalArgumentException("Invalid visual origin");
        if (!finite(direction) || !Float.isFinite(scale)) {
            throw new IllegalArgumentException("Non-finite Accelerator visual state");
        }
        double max = Math.max(Math.abs(direction.x), Math.max(Math.abs(direction.y), Math.abs(direction.z)));
        if (max == 0.0) throw new IllegalArgumentException("Visual direction must be nonzero");
        this.actorEntityId = actorEntityId;
        this.targetEntityId = targetEntityId;
        this.origin = origin;
        this.direction = new Vec3(direction.x / max, direction.y / max, direction.z / max).normalize();
        this.scale = Math.clamp(scale, 0.1f, 32.0f);
        this.durationTicks = Math.clamp(durationTicks, 1, 120);
    }

    private static boolean invalidCoordinate(double value) {
        return !Double.isFinite(value) || Math.abs(value) > 30_000_000.0;
    }

    private static boolean finite(@Nullable Vec3 vector) {
        return vector != null && Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }

    @Override
    public PacketType<ClientPacketListener, AcceleratorVisualPacket> getPacketType() {
        return PacketTypes.ACCELERATOR_VISUAL.get();
    }
}
