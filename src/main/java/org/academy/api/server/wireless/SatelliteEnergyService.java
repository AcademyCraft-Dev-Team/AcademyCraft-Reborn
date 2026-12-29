package org.academy.api.server.wireless;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.wireless.WirelessUser;
import org.academy.api.server.team.TeamRelations;
import org.academy.internal.common.misaka.MisakaNetworkPermission;
import org.academy.internal.common.world.level.block.entity.EnergyLaserTowerBlockEntity;
import org.academy.internal.common.world.level.block.entity.OwnedDevice;
import org.academy.internal.server.world.level.storage.MisakaNetworkGovernance;
import org.academy.internal.server.world.level.storage.MisakaNetworkRegistry;
import org.academy.internal.server.world.level.storage.MisakaRelayEntry;
import org.academy.internal.server.world.level.storage.MisakaRelayRegistry;
import org.academy.internal.server.world.level.storage.WirelessNetworkData;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.ToIntFunction;

/** Authorized satellite energy routing. Destination distance and dimension do not limit a route. */
public final class SatelliteEnergyService {
    private static final Map<MinecraftServer, PlayerBudgets> BUDGETS = new WeakHashMap<>();

    private SatelliteEnergyService() {
    }

    public record Network(UUID id, String name, boolean canRename) {
        public Network(UUID id, String name) {
            this(id, name, false);
        }
    }

    public static int playerChargeLimit(MinecraftServer server) {
        var academy = server.getAcademyCraftServer();
        return Math.max(0, academy.getGenericConfig().misakaEquipmentChargePerTick);
    }

    public static List<Network> availableNetworks(ServerPlayer player) {
        var server = player.level().getServer();
        var networks = MisakaNetworkRegistry.get(server);
        var candidates = new HashSet<>(networks.knownNetworkIds());
        for (var relay : MisakaRelayRegistry.get(server).all()) candidates.add(relay.networkId);
        var result = new ArrayList<Network>();
        var fallback = new HashMap<UUID, String>();
        var nodes = WirelessNetworkData.get(server.overworld());
        networks.nodeBindingsView().forEach((pos, id) -> {
            var config = nodes.getNodeConfig(pos);
            if (config != null && !config.name.isBlank())
                fallback.merge(id, config.name, (a, b) -> a.compareToIgnoreCase(b) <= 0 ? a : b);
        });
        for (var id : candidates) {
            if (!mayUse(player, id)) continue;
            String name = networks.name(id);
            result.add(new Network(id, name.isEmpty() ? fallback.getOrDefault(id, "") : name, canRename(player, id)));
        }
        result.sort(Comparator.comparing(Network::canRename).reversed()
                .thenComparing(Network::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Network::id));
        return List.copyOf(result);
    }

    public static boolean canRename(ServerPlayer player, UUID networkId) {
        var server = player.level().getServer();
        var governance = MisakaNetworkGovernance.get(server);
        if (governance.hasPermission(player, networkId, MisakaNetworkPermission.ADMIN)) return true;
        if (governance.hasEverIntegrated(networkId) || !governance.hasEmptyAdminList(networkId)) return false;
        return ownsFacility(player, networkId);
    }

    public static boolean mayUse(ServerPlayer player, @Nullable UUID networkId) {
        if (networkId == null) return false;
        var server = player.level().getServer();
        if (MisakaNetworkGovernance.get(server).hasPermission(player, networkId, MisakaNetworkPermission.ENERGY_USE)) {
            return true;
        }
        return ownsFacility(player, networkId);
    }

    private static boolean ownsFacility(ServerPlayer player, UUID networkId) {
        var server = player.level().getServer();
        for (var entry : MisakaRelayRegistry.get(server).listByNetwork(networkId)) {
            var tower = loadedTower(server, entry);
            if (tower != null && tower.isOwner(player)) return true;
        }
        for (var binding : MisakaNetworkRegistry.get(server).nodeBindingsView().entrySet()) {
            if (!networkId.equals(binding.getValue())) continue;
            var pos = binding.getKey();
            var chunk = server.overworld().getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk != null && chunk.getBlockEntity(pos) instanceof OwnedDevice owned && owned.isOwner(player)) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasOnlineSource(ServerPlayer player, UUID networkId) {
        return mayUse(player, networkId) && !sources(player.level().getServer(), networkId).isEmpty();
    }

    /** Includes current source storage, satellite output limits and this player's shared limit. */
    public static int availableEnergy(ServerPlayer player, UUID networkId) {
        if (!mayUse(player, networkId)) return 0;
        var server = player.level().getServer();
        int remaining = remainingPlayerBudget(server, player.getUUID());
        long available = 0;
        for (var source : sources(server, networkId)) {
            available += source.extractEnergy(remaining, true);
        }
        return (int) Math.min(remaining, available);
    }

    /** Charges a living subject using the payer's energy permission and shared receive budget. */
    public static int chargeEquipment(ServerPlayer payer, LivingEntity subject, UUID networkId, int maxTransfer) {
        if (subject.level().getServer() != payer.level().getServer() || !subject.isAlive()
                || (payer != subject && !TeamRelations.areAllied(payer, subject))) return 0;
        return transfer(payer, networkId, maxTransfer, source -> EquipmentEnergy.charge(subject, source, maxTransfer));
    }

    /** Server-authorized machine receivers can share the same satellite route and payer limit. */
    public static int chargeReceiver(ServerPlayer payer, UUID networkId, WirelessUser receiver, int maxTransfer) {
        return transfer(payer, networkId, maxTransfer, source -> {
            int accepted = receiver.receiveEnergy(source.getEnergyStored(), true);
            int extracted = source.extractEnergy(accepted, false);
            int inserted = receiver.receiveEnergy(extracted, false);
            if (inserted < extracted) source.receiveEnergy(extracted - inserted, false);
            return inserted;
        });
    }

    private static int transfer(ServerPlayer payer, UUID networkId, int requested,
                                ToIntFunction<WirelessUser> transfer) {
        var server = payer.level().getServer();
        if (!server.isSameThread()) throw new IllegalStateException("Satellite energy requires the server thread");
        if (requested <= 0 || !mayUse(payer, networkId)) return 0;
        int limit = Math.min(requested, remainingPlayerBudget(server, payer.getUUID()));
        int moved = 0;
        for (var route : sources(server, networkId)) {
            if (moved >= limit) break;
            var bounded = new BoundedSource(route, limit - moved);
            moved += transfer.applyAsInt(bounded);
        }
        budgets(server).used.merge(payer.getUUID(), moved, Integer::sum);
        return moved;
    }

    private static int remainingPlayerBudget(MinecraftServer server, UUID player) {
        return Math.max(0, playerChargeLimit(server) - budgets(server).used.getOrDefault(player, 0));
    }

    private static PlayerBudgets budgets(MinecraftServer server) {
        var result = BUDGETS.computeIfAbsent(server, ignored -> new PlayerBudgets());
        if (result.tick != server.getTickCount()) {
            result.tick = server.getTickCount();
            result.used.clear();
        }
        return result;
    }

    private static List<WirelessUser> sources(MinecraftServer server, UUID networkId) {
        var registry = MisakaRelayRegistry.get(server);
        var result = new ArrayList<WirelessUser>();
        for (var entry : registry.listByNetwork(networkId).stream()
                .sorted(Comparator.comparing(relay -> relay.satelliteId)).toList()) {
            if (entry.phase != MisakaRelayEntry.Phase.ORBIT || !entry.laserBound || !entry.powered) continue;
            var tower = loadedTower(server, entry);
            if (tower == null || !tower.isMain()
                    || !entry.satelliteId.equals(registry.laserBoundSatellite(entry.laserDimension, entry.laserPos))) continue;
            result.add(new TowerSource(tower));
        }
        return result;
    }

    private static @Nullable EnergyLaserTowerBlockEntity loadedTower(MinecraftServer server, MisakaRelayEntry entry) {
        var level = server.getLevel(entry.laserDimension);
        if (level == null) return null;
        var pos = entry.laserPos;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && chunk.getBlockEntity(pos) instanceof EnergyLaserTowerBlockEntity tower ? tower : null;
    }

    private static final class PlayerBudgets {
        private int tick = Integer.MIN_VALUE;
        private final Map<UUID, Integer> used = new HashMap<>();
    }

    private record TowerSource(EnergyLaserTowerBlockEntity tower) implements WirelessUser {
        public @Nullable BlockPos getConnectedNodePosition() { return tower.getConnectedNodePosition(); }
        public void setConnectedNodePosition(@Nullable BlockPos pos) { throw new UnsupportedOperationException(); }
        public int extractEnergy(int amount, boolean simulate) { return tower.extractSatelliteEnergy(amount, simulate); }
        public int receiveEnergy(int amount, boolean simulate) { return tower.receiveEnergy(amount, simulate); }
        public int getEnergyStored() { return tower.extractSatelliteEnergy(Integer.MAX_VALUE, true); }
        public int getMaxEnergyStorage() { return tower.getMaxEnergyStorage(); }
    }

    private static final class BoundedSource implements WirelessUser {
        private final WirelessUser source;
        private final int limit;
        private int used;

        private BoundedSource(WirelessUser source, int limit) {
            this.source = source;
            this.limit = limit;
        }

        public @Nullable BlockPos getConnectedNodePosition() { return source.getConnectedNodePosition(); }
        public void setConnectedNodePosition(@Nullable BlockPos pos) { throw new UnsupportedOperationException(); }
        public int extractEnergy(int amount, boolean simulate) {
            int extracted = source.extractEnergy(transferAmount(amount, limit - used), simulate);
            if (!simulate) used += extracted;
            return extracted;
        }
        public int receiveEnergy(int amount, boolean simulate) {
            int restored = source.receiveEnergy(transferAmount(amount, used), simulate);
            if (!simulate) used -= restored;
            return restored;
        }
        private static int transferAmount(int amount, int available) {
            return Math.clamp(amount, Math.min(0, available), available);
        }
        public int getEnergyStored() { return Math.min(limit - used, source.getEnergyStored()); }
        public int getMaxEnergyStorage() { return limit; }
    }
}
