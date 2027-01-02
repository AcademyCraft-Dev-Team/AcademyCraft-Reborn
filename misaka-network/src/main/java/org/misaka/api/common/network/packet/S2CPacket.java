package org.misaka.api.common.network.packet;

import com.mojang.logging.LogUtils;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.PacketType;
import net.neoforged.neoforge.common.NeoForge;
import org.misaka.MisakaNetwork;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.NetworkSystem;
import org.misaka.api.client.network.ClientReceiveContext;
import org.misaka.api.common.network.future.packet.FuturePacket;
import org.misaka.api.common.network.event.S2CPacketEvent;
import org.slf4j.Logger;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import java.util.concurrent.CopyOnWriteArrayList;

public final class S2CPacket implements Packet<ClientPacketListener> {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final PacketType<S2CPacket> TYPE = new PacketType<>(PacketFlow.CLIENTBOUND, MisakaNetwork.location("s2c_packet"));
    public static final StreamCodec<ByteBuf, S2CPacket> STREAM_CODEC = Packet.codec(
            S2CPacket::write, S2CPacket::new
    );

    private final int id;
    private final byte[] bytes;

    @FunctionalInterface
    public interface DecodeHook {
        boolean consume(S2CPacket outer, Clientbound packet, ClientReceiveContext context);
    }

    private static final CopyOnWriteArrayList<DecodeHook> HOOKS = new CopyOnWriteArrayList<>();

    public static void onDecoded(DecodeHook hook) {
        HOOKS.addIfAbsent(hook);
    }

    public static void sendRpc(ServerGamePacketListenerImpl listener, FuturePacket message) {
        listener.send(new S2CPacket(NetworkSystem.getPacketType(message.getClass()), message));
    }

    public S2CPacket(Clientbound packet) {
        this(NetworkSystem.getPacketType(packet.getClass()), packet);
    }

    private <P> S2CPacket(org.misaka.api.common.network.packet.PacketType<P> type, Object packet) {
        if (!type.acceptsOuter(PacketFlow.CLIENTBOUND)) throw new IllegalArgumentException("Invalid outer packet " + type);
        id = type.getPacketId();
        long start = NetworkSystem.isDebugInfo() ? System.nanoTime() : 0;
        bytes = type.encode(type.packetClass().cast(packet));
        if (start != 0) LOGGER.debug("[SEND][S2C] {} ID {} size {} in {} ns",
                type.packetClass().getSimpleName(), id, bytes.length, System.nanoTime() - start);
    }

    S2CPacket(ByteBuf source) {
        id = VarInt.read(source);
        if (id < 0) throw new IllegalArgumentException("Invalid packet ID");
        bytes = PacketBytes.read(source);
    }

    public void write(ByteBuf output) {
        VarInt.write(output, id);
        output.writeBytes(bytes);
    }

    int encodedSize() {
        return VarInt.getByteSize(id) + bytes.length;
    }

    @Override
    public PacketType<S2CPacket> type() {
        return TYPE;
    }

    @Override
    public void handle(ClientPacketListener handler) {
        PacketUtils.ensureRunningOnSameThread(this, handler, Minecraft.getInstance().packetProcessor());
        if (!handler.isAcceptingMessages() || Minecraft.getInstance().getConnection() != handler) return;
        var type = NetworkSystem.getPacketTypeById(id);
        if (!type.acceptsOuter(PacketFlow.CLIENTBOUND)) return;
        if (NeoForge.EVENT_BUS.post(new S2CPacketEvent(this)).isCanceled()) return;
        if (NetworkSystem.isDebugInfo()) LOGGER.debug("[RECEIVE][S2C] {} ID {} size {}",
                type.packetClass().getSimpleName(), id, bytes.length);
        try {
            var packet = type.decode(bytes);
            var context = new ClientReceiveContext(handler);
            if (packet instanceof FuturePacket envelope) {
                MisakaNetworkClient.FUTURE_MANAGER.receive(envelope, context);
                return;
            }
            var message = (Clientbound) packet;
            for (var hook : HOOKS) {
                if (hook.consume(this, message, context)) return;
            }
            MisakaNetworkClient.NETWORK_MANAGER.dispatchPacket(message, context);
        } catch (Exception e) {
            LOGGER.error("Exception processing S2C packet {} ID {}", type.packetClass().getSimpleName(), id, e);
        }
    }
}
