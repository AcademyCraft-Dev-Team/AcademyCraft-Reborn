package org.academy.internal.server.ability;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.util.ServerPlayerUtil;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.packet.Clientbound;

public final class AbilityVisualBroadcast {
    private static final double RANGE_SQUARED = 96.0 * 96.0;

    private AbilityVisualBroadcast() {
    }

    public static void send(ServerLevel level, Vec3 position, Clientbound packet) {
        for (var observer : level.players()) {
            if (!ServerPlayerUtil.isOnline(observer)) continue;
            if (observer.distanceToSqr(position) <= RANGE_SQUARED) MisakaNetworkServer.send(observer, packet);
        }
    }
}
