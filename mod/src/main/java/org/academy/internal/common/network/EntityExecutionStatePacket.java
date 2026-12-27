package org.academy.internal.common.network;

import org.academy.api.common.network.AcademyStreamCodecs;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.entity.EntityExecutionContext;
import org.academy.internal.client.ability.EntityExecutionClient;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.UUID;

@PacketTarget(ThreadType.CLIENT)
public final class EntityExecutionStatePacket extends Packet<ClientPacketListener, EntityExecutionStatePacket> {
    public static final int PREPARING = 0;
    public static final int REMOVED = 1;
    public static final int CANCELLED = 2;
    public static final StreamCodec<ByteBuf, EntityExecutionStatePacket> CODEC = StreamCodec.of(
            (buffer, packet) -> packet.write(buffer), EntityExecutionStatePacket::read);
    public final UUID executionId;
    public final UUID targetId;
    public final ResourceLocation dimension;
    public final int entityId;
    public final int phase;
    public final Vec3 position;
    public final float yaw;
    public final float width;
    public final float height;
    public final int delayTicks;

    public EntityExecutionStatePacket(UUID executionId, UUID targetId, ResourceLocation dimension, int entityId,
            int phase, Vec3 position, float yaw, float width, float height, int delayTicks) {
        this.executionId = executionId;
        this.targetId = targetId;
        this.dimension = dimension;
        this.entityId = entityId;
        this.phase = phase;
        this.position = position;
        this.yaw = yaw;
        this.width = width;
        this.height = height;
        this.delayTicks = delayTicks;
    }

    public static EntityExecutionStatePacket of(EntityExecutionContext context, int phase, int ticks) {
        var target = context.target();
        return new EntityExecutionStatePacket(context.executionId(), target.getUUID(),
                target.level().dimension().location(), target.getId(), phase, target.position(),
                target.getYRot(), target.getBbWidth(), target.getBbHeight(), ticks);
    }

    private void write(ByteBuf buffer) {
        writeUuid(buffer, executionId);
        writeUuid(buffer, targetId);
        ResourceLocation.STREAM_CODEC.encode(buffer, dimension);
        buffer.writeInt(entityId).writeByte(phase);
        AcademyStreamCodecs.VEC3.encode(buffer, position);
        buffer.writeFloat(yaw).writeFloat(width).writeFloat(height).writeInt(delayTicks);
    }

    private static EntityExecutionStatePacket read(ByteBuf buffer) {
        var executionId = readUuid(buffer);
        var targetId = readUuid(buffer);
        var dimension = ResourceLocation.STREAM_CODEC.decode(buffer);
        int entityId = buffer.readInt();
        int phase = buffer.readUnsignedByte();
        var position = AcademyStreamCodecs.VEC3.decode(buffer);
        float yaw = buffer.readFloat(), width = buffer.readFloat(), height = buffer.readFloat();
        int ticks = buffer.readInt();
        if (phase > CANCELLED || !Double.isFinite(position.lengthSqr()) || !Float.isFinite(yaw)
                || !Float.isFinite(width) || !Float.isFinite(height) || width < 0 || height < 0
                || width > 1024 || height > 1024 || ticks < 0 || ticks > 1200) {
            throw new IllegalArgumentException("Invalid execution state packet");
        }
        return new EntityExecutionStatePacket(executionId, targetId, dimension, entityId,
                phase, position, yaw, width, height, ticks);
    }

    static void writeUuid(ByteBuf buffer, UUID id) {
        buffer.writeLong(id.getMostSignificantBits()).writeLong(id.getLeastSignificantBits());
    }

    static UUID readUuid(ByteBuf buffer) {
        return new UUID(buffer.readLong(), buffer.readLong());
    }

    @Override
    public PacketType<ClientPacketListener, EntityExecutionStatePacket> getPacketType() {
        return PacketTypes.ENTITY_EXECUTION_STATE.get();
    }

    public static void initClient() {
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
        EntityExecutionClient.initialize();
    }

    public static final class Client {
        private Client() {
        }

        @SubscribePacket
        public static void handle(EntityExecutionStatePacket packet) {
            EntityExecutionClient.accept(packet);
        }
    }
}
