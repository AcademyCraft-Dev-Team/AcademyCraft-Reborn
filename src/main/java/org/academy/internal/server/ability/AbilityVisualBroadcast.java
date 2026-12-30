package org.academy.internal.server.ability;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.util.ServerPlayerUtil;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.packet.Packet;

public final class AbilityVisualBroadcast {
    private static final double RANGE_SQUARED = 96.0 * 96.0;

    private AbilityVisualBroadcast() {
    }

    public static <P extends Packet<ClientPacketListener, P>> void send(ServerLevel level, Vec3 position, P packet) {
        for (var observer : level.players()) {
            if (!ServerPlayerUtil.isOnline(observer)) continue;
            if (observer.distanceToSqr(position) <= RANGE_SQUARED) MisakaNetworkServer.send(observer, packet);
        }
    }
}
