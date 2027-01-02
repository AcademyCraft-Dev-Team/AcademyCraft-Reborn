package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.server.misaka.MisakaEquipmentCharging;
import org.academy.internal.server.wireless.SatelliteEnergyService;
import org.academy.internal.server.world.level.storage.MisakaNetworkRegistry;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import java.util.UUID;

public final class RenameMisakaNetworkPacket implements Serverbound {
    private static final StreamCodec<ByteBuf, String> NAME = ByteBufCodecs.stringUtf8(48);
    public static final StreamCodec<ByteBuf, RenameMisakaNetworkPacket> CODEC = StreamCodec.of(
            (buf, packet) -> {
                MisakaPacketCodecs.encodeUuid(buf, packet.networkId);
                NAME.encode(buf, packet.name);
            }, buf -> new RenameMisakaNetworkPacket(MisakaPacketCodecs.decodeUuid(buf), NAME.decode(buf)));
    private static boolean initialized;
    private final UUID networkId;
    private final String name;

    public RenameMisakaNetworkPacket(UUID networkId, String name) {
        this.networkId = networkId;
        this.name = name;
    }

    public static synchronized void initServer() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Server {
        @SubscribePacket
        public static void handle(RenameMisakaNetworkPacket packet, ServerReceiveContext received) {
            var player = received.player();
            if (!SatelliteEnergyService.canRename(player, packet.networkId)
                    || !MisakaNetworkRegistry.get(player.serverLevel().getServer()).rename(packet.networkId, packet.name)) {
                player.sendSystemMessage(Component.translatable("app.academy.misaka_energy.rename_failed"));
            }
            MisakaEquipmentCharging.sync(player);
        }
    }
}
