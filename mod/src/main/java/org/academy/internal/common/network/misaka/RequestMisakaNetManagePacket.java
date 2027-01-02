package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.server.misaka.MisakaNetManageSupport;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;

import java.util.UUID;

public final class RequestMisakaNetManagePacket
        implements Serverbound {
    public static final StreamCodec<ByteBuf, RequestMisakaNetManagePacket> CODEC = StreamCodec.composite(
            MisakaPacketCodecs.UUID_STREAM_CODEC,
            RequestMisakaNetManagePacket::misakaUuid,
            ByteBufCodecs.VAR_INT,
            RequestMisakaNetManagePacket::pageIndex,
            RequestMisakaNetManagePacket::new
    );
    private static boolean serverInitialized;

    private final UUID misakaUuid;
    private final int pageIndex;

    public RequestMisakaNetManagePacket(UUID misakaUuid, int pageIndex) {
        this.misakaUuid = misakaUuid;
        this.pageIndex = pageIndex;
    }

    public static synchronized void initServer() {
        if (serverInitialized) {
            return;
        }
        serverInitialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public UUID misakaUuid() {
        return misakaUuid;
    }

    public int pageIndex() {
        return pageIndex;
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void handle(RequestMisakaNetManagePacket packet, ServerReceiveContext received) {
            var player = received.player();
            MisakaNetManageSupport.sendManagePage(player, packet.misakaUuid(), packet.pageIndex());
        }
    }
}
