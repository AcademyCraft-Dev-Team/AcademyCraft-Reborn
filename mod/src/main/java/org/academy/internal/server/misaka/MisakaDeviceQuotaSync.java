package org.academy.internal.server.misaka;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.misaka.MisakaComputeDevices;
import org.academy.internal.common.network.misaka.MisakaDeviceQuotaSyncPacket;
import org.academy.internal.common.util.ServerHost;
import org.academy.internal.server.util.PlayerSnapshotSync;
import org.academy.internal.server.world.level.storage.MisakaPlayerDeviceAllocations;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;

public final class MisakaDeviceQuotaSync {
    private static final PlayerSnapshotSync<MisakaDeviceQuotaSyncPacket> SNAPSHOTS =
            new PlayerSnapshotSync<>(MisakaDeviceQuotaSync::sameQuota);

    private MisakaDeviceQuotaSync() {
    }

    static boolean sameQuota(MisakaDeviceQuotaSyncPacket last, MisakaDeviceQuotaSyncPacket next) {
        return Float.compare(last.playerBudgetMskPerSec(), next.playerBudgetMskPerSec()) == 0
                && last.remainingPercentSlots() == next.remainingPercentSlots() && last.rows().equals(next.rows());
    }

    static void clear(UUID player) {
        SNAPSHOTS.remove(player);
    }

    static void clearRuntime() {
        SNAPSHOTS.clear();
    }

    public static void syncAll(@Nullable MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sync(player, false);
        }
    }

    public static void sync(@Nullable ServerPlayer player) {
        if (player == null || ServerHost.server(player.serverLevel()) == null) {
            return;
        }
        sync(player, true);
    }

    private static void sync(ServerPlayer player, boolean force) {
        var access = ServerMisakaComputeAccess.INSTANCE;
        var stored = MisakaPlayerDeviceAllocations.get(player.serverLevel().getServer());
        var effective = access.effectiveSnapshot(player);
        var lastAll = stored.lastPercents(player.getUUID());
        var rows = new ArrayList<MisakaDeviceQuotaSyncPacket.DeviceQuotaRow>();
        var seen = new HashSet<>(effective.keySet());
        seen.addAll(lastAll.keySet());
        for (var id : seen.stream().sorted().toList()) {
            var device = MisakaComputeDevices.get(id);
            boolean present = device != null && MisakaDevicePresence.isPresent(player, device);
            rows.add(new MisakaDeviceQuotaSyncPacket.DeviceQuotaRow(
                    id,
                    effective.getOrDefault(id, 0),
                    lastAll.getOrDefault(id, 0),
                    present
            ));
        }
        var packet = new MisakaDeviceQuotaSyncPacket(
                access.playerBudgetMskPerSecond(player),
                access.remainingPercentSlots(player),
                rows
        );
        SNAPSHOTS.sync(player.getUUID(), player.serverLevel().getServer().getTickCount(), packet, force,
                update -> MisakaNetworkServer.send(player, update));
    }
}
