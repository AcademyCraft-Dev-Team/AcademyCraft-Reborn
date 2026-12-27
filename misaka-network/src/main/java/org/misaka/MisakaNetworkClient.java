package org.misaka;

import net.minecraft.network.Connection;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.jspecify.annotations.Nullable;
import org.misaka.api.client.network.future.FutureManagerClient;
import org.misaka.api.common.network.NetworkManager;
import org.misaka.api.common.network.packet.C2SPacket;
import org.misaka.api.common.network.packet.Packet;

public final class MisakaNetworkClient {
    public static volatile @Nullable Connection connection;
    public static final NetworkManager NETWORK_MANAGER = new NetworkManager();
    public static final FutureManagerClient FUTURE_MANAGER = new FutureManagerClient();

    static {
        NETWORK_MANAGER.register(FUTURE_MANAGER);
    }

    public static void send(net.minecraft.network.protocol.Packet<?> packet) {
        var current = connection;
        if (current != null) {
            current.send(packet);
        }
    }

    public static <P extends Packet<ServerGamePacketListenerImpl, P>> void send(P packet) {
        send(new C2SPacket(packet));
    }

    private MisakaNetworkClient() {
    }
}
