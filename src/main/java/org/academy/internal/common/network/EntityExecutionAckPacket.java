package org.academy.internal.common.network;

import org.misaka.api.server.network.ServerReceiveContext;
import org.misaka.api.common.network.packet.Serverbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.server.entity.EntityExecutionRuntime;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.UUID;

public final class EntityExecutionAckPacket implements Serverbound {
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

    public static void initServer() {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void handle(EntityExecutionAckPacket packet, ServerReceiveContext received) {
            EntityExecutionRuntime.acknowledge(received.player(),
                    packet.executionId, packet.targetId, packet.clean);
        }
    }
}
