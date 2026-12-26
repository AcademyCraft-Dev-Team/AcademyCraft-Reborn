package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.server.misaka.MisakaEquipmentCharging;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.UUID;

@PacketTarget(ThreadType.SERVER)
public final class MisakaEquipmentChargingPacket extends Packet<ServerGamePacketListenerImpl, MisakaEquipmentChargingPacket> {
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

    @Override
    public @NonNull PacketType<ServerGamePacketListenerImpl, MisakaEquipmentChargingPacket> getPacketType() {
        return PacketTypes.MISAKA_EQUIPMENT_CHARGING.get();
    }

    public static final class Server {
        @SubscribePacket
        public static void handle(MisakaEquipmentChargingPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (packet.configure) MisakaEquipmentCharging.configure(player, packet.networkId, packet.enabled);
            else MisakaEquipmentCharging.sync(player);
        }
    }
}
