package org.academy.internal.common.network;

import org.academy.api.common.network.AcademyStreamCodecs;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.effect.CutPlane;
import org.academy.api.common.effect.EntityCutEffectRequest;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.Objects;
import java.util.UUID;

@PacketTarget(ThreadType.CLIENT)
public final class EntityCutEffectPacket extends Packet<ClientPacketListener, EntityCutEffectPacket> {
    public static final StreamCodec<ByteBuf, EntityCutEffectPacket> CODEC = StreamCodec.of(
            EntityCutEffectPacket::write, EntityCutEffectPacket::read);
    private final EntityCutEffectRequest request;

    public EntityCutEffectPacket(EntityCutEffectRequest request) {
        this.request = Objects.requireNonNull(request, "request");
    }

    public EntityCutEffectRequest request() {
        return request;
    }

    private static void write(ByteBuf buffer, EntityCutEffectPacket packet) {
        var request = packet.request;
        writeUuid(buffer, request.sessionId());
        writeUuid(buffer, request.targetId());
        ResourceLocation.STREAM_CODEC.encode(buffer, request.dimension());
        buffer.writeInt(request.entityId()).writeByte(request.phase().ordinal());
        AcademyStreamCodecs.VEC3.encode(buffer, request.plane().point());
        AcademyStreamCodecs.VEC3.encode(buffer, request.plane().normal());
        buffer.writeLong(request.expiresAtGameTime());
    }

    private static EntityCutEffectPacket read(ByteBuf buffer) {
        var session = readUuid(buffer);
        var target = readUuid(buffer);
        var dimension = ResourceLocation.STREAM_CODEC.decode(buffer);
        var entityId = buffer.readInt();
        var phase = buffer.readUnsignedByte();
        var phases = EntityCutEffectRequest.Phase.values();
        if (phase >= phases.length) throw new IllegalArgumentException("Unknown cut effect phase");
        var plane = new CutPlane(AcademyStreamCodecs.VEC3.decode(buffer), AcademyStreamCodecs.VEC3.decode(buffer));
        return new EntityCutEffectPacket(new EntityCutEffectRequest(session, target, dimension,
                entityId, phases[phase], plane, buffer.readLong()));
    }

    @Override
    public PacketType<ClientPacketListener, EntityCutEffectPacket> getPacketType() {
        return PacketTypes.ENTITY_CUT_EFFECT.get();
    }

    private static void writeUuid(ByteBuf buffer, UUID id) {
        buffer.writeLong(id.getMostSignificantBits()).writeLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(ByteBuf buffer) {
        return new UUID(buffer.readLong(), buffer.readLong());
    }
}
