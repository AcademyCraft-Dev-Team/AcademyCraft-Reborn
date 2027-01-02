package org.academy.internal.common.network.misaka;

import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.server.misaka.MisakaNetManageSupport;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.UUID;

/**
 * Eject a sister from the network opened through {@code misakaUuid}'s manage console.
 */

public final class DisconnectMisakaFromNetworkPacket
        implements Serverbound {
    public static final StreamCodec<ByteBuf, DisconnectMisakaFromNetworkPacket> CODEC = StreamCodec.composite(
            MisakaPacketCodecs.UUID_STREAM_CODEC,
            DisconnectMisakaFromNetworkPacket::misakaUuid,
            MisakaPacketCodecs.UUID_STREAM_CODEC,
            DisconnectMisakaFromNetworkPacket::targetMisakaUuid,
            ByteBufCodecs.VAR_INT,
            DisconnectMisakaFromNetworkPacket::pageIndex,
            DisconnectMisakaFromNetworkPacket::new
    );
    private static boolean serverInitialized;

    private final UUID misakaUuid;
    private final UUID targetMisakaUuid;
    private final int pageIndex;

    public DisconnectMisakaFromNetworkPacket(UUID misakaUuid, UUID targetMisakaUuid, int pageIndex) {
        this.misakaUuid = misakaUuid;
        this.targetMisakaUuid = targetMisakaUuid;
        this.pageIndex = pageIndex;
    }

    public UUID misakaUuid() {
        return misakaUuid;
    }

    public UUID targetMisakaUuid() {
        return targetMisakaUuid;
    }

    public int pageIndex() {
        return pageIndex;
    }

    public static synchronized void initServer() {
        if (serverInitialized) {
            return;
        }
        serverInitialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void handle(DisconnectMisakaFromNetworkPacket packet, ServerReceiveContext received) {
            var player = received.player();
            if (MisakaNetManageSupport.disconnectSister(
                    player,
                    packet.misakaUuid(),
                    packet.targetMisakaUuid()
            )) {
                MisakaNetManageSupport.sendManagePage(player, packet.misakaUuid(), packet.pageIndex());
            }
        }
    }
}
