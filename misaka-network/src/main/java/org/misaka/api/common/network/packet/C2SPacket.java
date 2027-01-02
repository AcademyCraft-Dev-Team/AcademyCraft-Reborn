package org.misaka.api.common.network.packet;

import com.mojang.logging.LogUtils;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.PacketType;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.common.NeoForge;
import org.misaka.MisakaNetwork;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.NetworkSystem;
import org.misaka.api.server.network.ServerReceiveContext;
import org.misaka.api.common.network.future.packet.FuturePacket;
import org.misaka.api.common.network.event.C2SPacketEvent;
import org.slf4j.Logger;

public final class C2SPacket implements Packet<ServerGamePacketListenerImpl> {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final PacketType<C2SPacket> TYPE = new PacketType<>(PacketFlow.SERVERBOUND, MisakaNetwork.location("c2s_packet"));
    public static final StreamCodec<ByteBuf, C2SPacket> STREAM_CODEC = Packet.codec(
            C2SPacket::write, C2SPacket::new
    );

    private final int id;
    private final byte[] bytes;

    public static C2SPacket rpc(FuturePacket message) {
        return new C2SPacket(NetworkSystem.getPacketType(message.getClass()), message);
    }

    public C2SPacket(Serverbound packet) {
        this(NetworkSystem.getPacketType(packet.getClass()), packet);
    }

    private <P> C2SPacket(org.misaka.api.common.network.packet.PacketType<P> type, Object packet) {
        if (!type.acceptsOuter(PacketFlow.SERVERBOUND)) throw new IllegalArgumentException("Invalid outer packet " + type);
        id = type.getPacketId();
        long start = NetworkSystem.isDebugInfo() ? System.nanoTime() : 0;
        bytes = type.encode(type.packetClass().cast(packet));
        if (start != 0) LOGGER.debug("[SEND][C2S] {} ID {} size {} in {} ns",
                type.packetClass().getSimpleName(), id, bytes.length, System.nanoTime() - start);
    }

    private C2SPacket(ByteBuf source) {
        id = VarInt.read(source);
        if (id < 0) throw new IllegalArgumentException("Invalid packet ID");
        bytes = PacketBytes.read(source);
    }

    public void write(ByteBuf output) {
        VarInt.write(output, id);
        output.writeBytes(bytes);
    }

    @Override
    public PacketType<C2SPacket> type() {
        return TYPE;
    }

    @Override
    public void handle(ServerGamePacketListenerImpl handler) {
        PacketUtils.ensureRunningOnSameThread(this, handler, handler.server.packetProcessor());
        if (!handler.isAcceptingMessages() || handler.player.connection != handler) return;
        var type = NetworkSystem.getPacketTypeById(id);
        if (!type.acceptsOuter(PacketFlow.SERVERBOUND)) return;
        if (NeoForge.EVENT_BUS.post(new C2SPacketEvent(this)).isCanceled()) return;
        if (NetworkSystem.isDebugInfo()) LOGGER.debug("[RECEIVE][C2S] {} ID {} size {}",
                type.packetClass().getSimpleName(), id, bytes.length);
        try {
            var packet = type.decode(bytes);
            var context = new ServerReceiveContext(handler);
            if (packet instanceof FuturePacket envelope) {
                MisakaNetworkServer.FUTURE_MANAGER.receive(envelope, context);
                return;
            }
            var message = (Serverbound) packet;
            MisakaNetworkServer.NETWORK_MANAGER.dispatchPacket(message, context);
        } catch (Exception e) {
            LOGGER.error("Exception processing C2S packet {} ID {}", type.packetClass().getSimpleName(), id, e);
        }
    }
}
