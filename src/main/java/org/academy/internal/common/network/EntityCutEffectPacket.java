package org.academy.internal.common.network;

import org.misaka.api.common.network.packet.Clientbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.effect.CutPlane;
import org.academy.api.common.effect.EntityCutEffectRequest;

import java.util.Objects;
import java.util.UUID;

/** Client handlers register separately; loading this packet does not initialize a renderer. */

public final class EntityCutEffectPacket implements Clientbound {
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
        Identifier.STREAM_CODEC.encode(buffer, request.dimension());
        buffer.writeInt(request.entityId()).writeByte(request.phase().ordinal());
        Vec3.STREAM_CODEC.encode(buffer, request.plane().point());
        Vec3.STREAM_CODEC.encode(buffer, request.plane().normal());
        buffer.writeLong(request.expiresAtGameTime());
    }

    private static EntityCutEffectPacket read(ByteBuf buffer) {
        var session = readUuid(buffer);
        var target = readUuid(buffer);
        var dimension = Identifier.STREAM_CODEC.decode(buffer);
        var entityId = buffer.readInt();
        var phase = buffer.readUnsignedByte();
        var phases = EntityCutEffectRequest.Phase.values();
        if (phase >= phases.length) throw new IllegalArgumentException("Unknown cut effect phase");
        var plane = new CutPlane(Vec3.STREAM_CODEC.decode(buffer), Vec3.STREAM_CODEC.decode(buffer));
        return new EntityCutEffectPacket(new EntityCutEffectRequest(session, target, dimension,
                entityId, phases[phase], plane, buffer.readLong()));
    }

    private static void writeUuid(ByteBuf buffer, UUID id) {
        buffer.writeLong(id.getMostSignificantBits()).writeLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(ByteBuf buffer) {
        return new UUID(buffer.readLong(), buffer.readLong());
    }
}
