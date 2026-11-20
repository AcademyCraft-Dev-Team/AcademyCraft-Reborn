package org.academy.internal.server.misaka;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.server.wireless.EquipmentEnergy;
import org.academy.api.server.wireless.SatelliteEnergyService;
import org.academy.internal.common.network.misaka.MisakaEquipmentEnergyPacket;
import org.academy.internal.server.world.level.storage.MisakaEquipmentChargingData;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.Collections;
import java.util.ArrayList;
import java.util.UUID;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Automatic equipment charging after satellite maintenance has settled for the server tick. */
public final class MisakaEquipmentCharging {
    private static final Map<MinecraftServer, Map<UUID, Integer>> LAST_CHARGES = new WeakHashMap<>();
    private MisakaEquipmentCharging() {
    }

    public static void tick(MinecraftServer server) {
        var charges = new HashMap<UUID, Integer>();
        LAST_CHARGES.put(server, charges);
        var preferences = MisakaEquipmentChargingData.get(server);
        var players = new ArrayList<>(server.getPlayerList().getPlayers());
        if (players.isEmpty()) return;
        Collections.rotate(players, Math.floorMod(server.getTickCount(), players.size()));
        for (var player : players) {
            var settings = preferences.settings(player.getUUID());
            if (!settings.enabled()) continue;
            var network = settings.networkId().orElse(null);
            if (network != null) {
                charges.put(player.getUUID(), SatelliteEnergyService.chargeEquipment(player, player, network,
                        SatelliteEnergyService.playerChargeLimit(server)));
            }
        }
    }

    public static void configure(ServerPlayer player, @Nullable UUID network, boolean enabled) {
        if (enabled && network != null && !SatelliteEnergyService.mayUse(player, network)) {
            sync(player);
            return;
        }
        MisakaEquipmentChargingData.get(player.level().getServer()).configure(player.getUUID(), network, enabled);
        sync(player);
    }

    public static MisakaEquipmentEnergyPacket status(ServerPlayer player) {
        var server = player.level().getServer();
        var settings = MisakaEquipmentChargingData.get(server).settings(player.getUUID());
        var equipment = EquipmentEnergy.snapshot(player);
        UUID network = settings.networkId().orElse(null);
        int transferred = LAST_CHARGES.getOrDefault(server, Map.of()).getOrDefault(player.getUUID(), 0);
        String state;
        if (!settings.enabled()) state = "disabled";
        else if (network == null) state = "no_network";
        else if (!SatelliteEnergyService.mayUse(player, network)) state = "no_permission";
        else if (equipment.isEmpty()) state = "no_equipment";
        else if (equipment.stream().allMatch(item -> item.stored() >= item.capacity())) state = "full";
        else if (!SatelliteEnergyService.hasOnlineSource(player, network)) state = "source_offline";
        else if (transferred <= 0 && SatelliteEnergyService.availableEnergy(player, network) <= 0) state = "waiting";
        else state = "charging";
        return new MisakaEquipmentEnergyPacket(settings.enabled(), network, state, transferred,
                SatelliteEnergyService.playerChargeLimit(server), SatelliteEnergyService.availableNetworks(player), equipment);
    }

    public static void sync(ServerPlayer player) {
        MisakaNetworkServer.send(player, status(player));
        MisakaEquipmentRuntime.sync(player);
    }
}
