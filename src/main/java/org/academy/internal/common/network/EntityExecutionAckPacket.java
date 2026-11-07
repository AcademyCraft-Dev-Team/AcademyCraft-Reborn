package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.academy.internal.server.entity.EntityExecutionRuntime;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.UUID;

@PacketTarget(ThreadType.SERVER)
public final class EntityExecutionAckPacket extends Packet<ServerGamePacketListenerImpl, EntityExecutionAckPacket> {
    public static final StreamCodec<ByteBuf, EntityExecutionAckPacket> CODEC = StreamCodec.of(
            (buffer, packet) -> {
                EntityExecutionStatePacket.writeUuid(buffer, packet.executionId);
                EntityExecutionStatePacket.writeUuid(buffer, packet.targetId);
                buffer.writeBoolean(packet.clean);
            }, buffer -> new EntityExecutionAckPacket(EntityExecutionStatePacket.readUuid(buffer),
                    EntityExecutionStatePacket.readUuid(buffer), buffer.readBoolean()));
    public final UUID executionId;
    public final UUID targetId;
    public final boolean clean;

    public EntityExecutionAckPacket(UUID executionId, UUID targetId, boolean clean) {
        this.executionId = executionId;
        this.targetId = targetId;
        this.clean = clean;
    }

    @Override
    public PacketType<ServerGamePacketListenerImpl, EntityExecutionAckPacket> getPacketType() {
        return PacketTypes.ENTITY_EXECUTION_ACK.get();
    }

    public static void initServer() {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void handle(EntityExecutionAckPacket packet) {
            EntityExecutionRuntime.acknowledge(packet.getPacketListener().getPlayer(),
                    packet.executionId, packet.targetId, packet.clean);
        }
    }
}
