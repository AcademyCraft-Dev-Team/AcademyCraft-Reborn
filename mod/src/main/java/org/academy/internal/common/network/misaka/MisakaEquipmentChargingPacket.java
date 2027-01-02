package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.server.misaka.MisakaEquipmentCharging;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;

import java.util.UUID;

public final class MisakaEquipmentChargingPacket implements Serverbound {
    public static final StreamCodec<ByteBuf, MisakaEquipmentChargingPacket> CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeBoolean(packet.configure);
                buf.writeBoolean(packet.enabled);
                buf.writeBoolean(packet.networkId != null);
                if (packet.networkId != null) MisakaPacketCodecs.encodeUuid(buf, packet.networkId);
            }, buf -> {
                boolean configure = buf.readBoolean();
                boolean enabled = buf.readBoolean();
                UUID network = buf.readBoolean() ? MisakaPacketCodecs.decodeUuid(buf) : null;
                return new MisakaEquipmentChargingPacket(configure, enabled, network);
            });

    private static boolean initialized;
    private final boolean configure;
    private final boolean enabled;
    private final @Nullable UUID networkId;

    public MisakaEquipmentChargingPacket(boolean configure, boolean enabled, @Nullable UUID networkId) {
        this.configure = configure;
        this.enabled = enabled;
        this.networkId = networkId;
    }

    public static synchronized void initServer() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Server {
        @SubscribePacket
        public static void handle(MisakaEquipmentChargingPacket packet, ServerReceiveContext received) {
            var player = received.player();
            if (packet.configure) MisakaEquipmentCharging.configure(player, packet.networkId, packet.enabled);
            else MisakaEquipmentCharging.sync(player);
        }
    }
}
