package org.misaka;

import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.misaka.api.common.network.NetworkManager;
import org.misaka.api.common.network.packet.ClientboundBatch;
import org.misaka.api.common.network.packet.Clientbound;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import org.misaka.api.common.network.packet.S2CPacket;
import org.misaka.api.server.network.future.FutureManagerServer;

import java.util.List;
import java.util.function.Predicate;

@EventBusSubscriber
public final class MisakaNetworkServer {
    public static final NetworkManager<Serverbound, ServerReceiveContext> NETWORK_MANAGER =
            new NetworkManager<>(Serverbound.class, ServerReceiveContext.class);
    public static final FutureManagerServer FUTURE_MANAGER = new FutureManagerServer();

    public static void send(ServerPlayer player, Clientbound packet) {
        player.connection.send(new S2CPacket(packet));
    }

    public static void send(Connection connection, Clientbound packet) {
        connection.send(new S2CPacket(packet));
    }

    public static void send(ServerGamePacketListenerImpl listener, Clientbound packet) {
        listener.send(new S2CPacket(packet));
    }

    public static int broadcast(
            Iterable<ServerPlayer> players, Predicate<ServerPlayer> included, Clientbound packet) {
        int count = 0;
        S2CPacket encoded = null;
        for (var player : players) {
            if (!included.test(player)) continue;
            if (encoded == null) encoded = new S2CPacket(packet);
            player.connection.send(encoded);
            count++;
        }
        return count;
    }

    public static void sendBatch(ServerPlayer player, List<S2CPacket> packets) {
        ClientboundBatch.send(player, packets);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        FUTURE_MANAGER.cancelPending();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) FUTURE_MANAGER.disconnect(player.connection);
    }

    @SubscribeEvent
    public static void onGameShuttingDown(GameShuttingDownEvent event) {
        MisakaNetwork.shutdownExecutorService();
    }

    private MisakaNetworkServer() {
    }
}
