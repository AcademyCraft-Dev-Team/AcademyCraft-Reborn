package org.misaka;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.PlayChannel;
import org.misaka.api.common.network.packet.ClientboundBatch;
import org.misaka.api.client.network.future.FutureManagerClient;
import org.misaka.api.common.network.NetworkManager;
import org.misaka.api.common.network.packet.C2SPacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.common.network.packet.Clientbound;
import org.misaka.api.client.network.ClientReceiveContext;

import java.util.function.BiConsumer;

@EventBusSubscriber(Dist.CLIENT)
public final class MisakaNetworkClient {
    public static volatile @Nullable Connection connection;
    public static final NetworkManager<Clientbound, ClientReceiveContext> NETWORK_MANAGER =
            new NetworkManager<>(Clientbound.class, ClientReceiveContext.class);
    public static final FutureManagerClient FUTURE_MANAGER = new FutureManagerClient();

    public static void send(Packet<?> packet) {
        var current = connection;
        if (current != null && current.isConnected()) current.send(packet);
    }

    public static <T> void receive(IEventBus bus, PlayChannel.Clientbound<T> channel, BiConsumer<T, ClientPacketListener> receiver) {
        channel.receive((message, context) -> {
            var listener = Minecraft.getInstance().getConnection();
            if (listener != null && listener == context.listener() && listener.isAcceptingMessages()) {
                receiver.accept(message.value(), listener);
            }
        });
    }

    public static <T> void send(PlayChannel.Serverbound<T> channel, T value) {
        PacketDistributor.sendToServer(channel.message(value));
    }

    static void registerBatch(IEventBus bus) {
        receive(bus, ClientboundBatch.CHANNEL, ClientboundBatch::handle);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        if (connection == event.getConnection()) {
            connection = null;
            FUTURE_MANAGER.cancelPending();
        }
    }

    public static void send(Serverbound packet) {
        send(new C2SPacket(packet));
    }

    private MisakaNetworkClient() {
    }
}
