package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.academy.api.server.wireless.SatelliteEnergyService;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.server.misaka.MisakaEquipmentCharging;
import org.academy.internal.server.world.level.storage.MisakaNetworkRegistry;
import org.jspecify.annotations.NonNull;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.UUID;

@PacketTarget(ThreadType.SERVER)
public final class RenameMisakaNetworkPacket extends Packet<ServerGamePacketListenerImpl, RenameMisakaNetworkPacket> {
    private static final StreamCodec<ByteBuf, String> NAME = ByteBufCodecs.stringUtf8(48);
    public static final StreamCodec<ByteBuf, RenameMisakaNetworkPacket> CODEC = StreamCodec.of(
            (buf, packet) -> {
                MisakaPacketCodecs.encodeUuid(buf, packet.networkId);
                NAME.encode(buf, packet.name);
            }, buf -> new RenameMisakaNetworkPacket(MisakaPacketCodecs.decodeUuid(buf), NAME.decode(buf)));

    private final UUID networkId;
    private final String name;
    private static boolean initialized;

    public static synchronized void initServer() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public RenameMisakaNetworkPacket(UUID networkId, String name) {
        this.networkId = networkId;
        this.name = name;
    }

    @Override
    public @NonNull PacketType<ServerGamePacketListenerImpl, RenameMisakaNetworkPacket> getPacketType() {
        return PacketTypes.RENAME_MISAKA_NETWORK.get();
    }

    public static final class Server {
        @SubscribePacket
        public static void handle(RenameMisakaNetworkPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (!SatelliteEnergyService.canRename(player, packet.networkId)
                    || !MisakaNetworkRegistry.get(player.level().getServer()).rename(packet.networkId, packet.name)) {
                player.sendSystemMessage(Component.translatable("app.academy.misaka_energy.rename_failed"));
            }
            MisakaEquipmentCharging.sync(player);
        }
    }
}
