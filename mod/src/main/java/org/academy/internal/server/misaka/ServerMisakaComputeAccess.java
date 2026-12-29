package org.academy.internal.server.misaka;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.academy.AcademyCraft;
import org.academy.api.common.misaka.MisakaComputeAccess;
import org.academy.api.common.misaka.MisakaComputeDevice;
import org.academy.api.common.misaka.MisakaComputeDevices;
import org.academy.api.common.misaka.MisakaComputePresence;
import org.academy.api.common.misaka.MisakaComputeSpendMode;
import org.academy.internal.common.misaka.MisakaNetworkPermission;
import org.academy.internal.server.world.level.storage.MisakaNetworkAllocations;
import org.academy.internal.server.world.level.storage.MisakaNetworkGovernance;
import org.academy.internal.server.world.level.storage.MisakaPlayerDeviceAllocations;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ServerMisakaComputeAccess implements MisakaComputeAccess {
    public static final ServerMisakaComputeAccess INSTANCE = new ServerMisakaComputeAccess();

    private static final float EPS = 1.0e-5f;

    private final ConcurrentHashMap<UUID, Float> budgetMskPerSec = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> budgetNetwork = new HashMap<>();
    private final Map<UUID, Long> allocationRevision = new HashMap<>();
    private long nextRevision;

    private final ConcurrentHashMap<UUID, Map<ResourceLocation, Integer>> effectiveByPlayer = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<UUID, Set<ResourceLocation>> previouslyPresent = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<UUID, Float> actualRemaining = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Map<ResourceLocation, Float>> forceReserved = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Set<ResourceLocation>> touchedThisTick = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<UUID, LinkedHashMap<ResourceLocation, Float>> pendingCalls = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<UUID, Float> pendingPoolStart = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<UUID, Map<ResourceLocation, Float>> grantedThisTick = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<UUID, Float> actualShareAtOpen = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ResourceLocation, Long> lastErrorLogTick = new ConcurrentHashMap<>();

    private final ThreadLocal<Boolean> reentrantOnCompute = ThreadLocal.withInitial(() -> false);

    private @Nullable MinecraftServer server;

    private ServerMisakaComputeAccess() {
    }

    public void bindServer(MinecraftServer server) {
        this.server = server;
    }

    public void clearServer() {
        this.server = null;
        clearBudgets();
        effectiveByPlayer.clear();
        previouslyPresent.clear();
        actualRemaining.clear();
        forceReserved.clear();
        touchedThisTick.clear();
        pendingCalls.clear();
        pendingPoolStart.clear();
        grantedThisTick.clear();
        actualShareAtOpen.clear();
        lastErrorLogTick.clear();
        reentrantOnCompute.remove();
        MisakaDailyTicker.clearRuntime();
        MisakaLoadedSisterIndex.clearRuntime();
        MisakaOrbitalCharge.clearRuntime();
        MisakaEquipmentRuntime.clearRuntime();
        MisakaComputeContribution.clearRuntime();
        MisakaComputeUsageTracker.clear();
        MisakaNetworkCoverage.invalidate();
    }

    public void setPlayerBudget(UUID playerUuid, float mskPerSec) {
        setPlayerBudget(playerUuid, NO_NETWORK, mskPerSec);
    }

    void setPlayerBudget(@Nullable UUID playerUuid, UUID networkId, float mskPerSec) {
        if (playerUuid == null) {
            return;
        }
        budgetNetwork.put(playerUuid, networkId);
        if (!(mskPerSec > 0.0f) || !Float.isFinite(mskPerSec)) {
            budgetMskPerSec.remove(playerUuid);
        } else {
            budgetMskPerSec.put(playerUuid, mskPerSec);
        }
    }

    public void clearBudgets() {
        budgetMskPerSec.clear();
        budgetNetwork.clear();
        allocationRevision.clear();
    }

    public void clearPlayer(UUID uuid) {
        clearRequests(uuid);
        clearWindow(uuid);
        budgetMskPerSec.remove(uuid);
        budgetNetwork.remove(uuid);
        allocationRevision.remove(uuid);
        effectiveByPlayer.remove(uuid);
        previouslyPresent.remove(uuid);
    }

    private void clearRequests(UUID uuid) {
        touchedThisTick.remove(uuid);
        pendingCalls.remove(uuid);
        pendingPoolStart.remove(uuid);
        grantedThisTick.remove(uuid);
    }

    private void clearWindow(UUID uuid) {
        actualRemaining.remove(uuid);
        forceReserved.remove(uuid);
        actualShareAtOpen.remove(uuid);
    }

    public boolean hasDeviceConsumer(@Nullable ServerPlayer player) {
        if (player == null) {
            return false;
        }
        refreshPresence(player);
        var effective = effectiveByPlayer.get(player.getUUID());
        if (effective == null || effective.isEmpty()) {
            return false;
        }
        for (int value : effective.values()) {
            if (value > 0) {
                return true;
            }
        }
        var stored = MisakaPlayerDeviceAllocations.get(player.serverLevel().getServer());
        return stored.neverConfigured(player.getUUID()) && !MisakaDevicePresence.presentDevices(player).isEmpty();
    }

    public void tickPlayer(@Nullable ServerPlayer player) {
        if (player == null) {
            return;
        }
        refreshPresence(player);
        MisakaEquipmentRuntime.requestTick(player);
        flushPendingCalls(player);
        commitActualBurn(player);
        notifyFinalGrants(player);
        MisakaEquipmentRuntime.finalizeTick(player);
        MisakaOrbitalCharge.finalizeTickGrant(player);
        clearRequests(player.getUUID());
    }

    public void rollWindows(MinecraftServer server) {
        closeAllWindows(server);
        openAllWindows(server);
    }

    public void closeAllWindows(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            flushPendingCalls(player);
            closeWindow(player);
        }
    }

    public void openAllWindows(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            refreshPresence(player);
            openWindow(player);
        }
    }

    @Override
    public float consumeRate(@Nullable ServerPlayer player, @Nullable ResourceLocation deviceId, float mskPerSecond) {
        if (reentrantOnCompute.get()) {
            return 0.0f;
        }
        if (player == null || deviceId == null) {
            return 0.0f;
        }
        var device = MisakaComputeDevices.get(deviceId);
        if (device == null || device.spendMode() != MisakaComputeSpendMode.ACTUAL) {
            return 0.0f;
        }
        if (!Float.isFinite(mskPerSecond) || mskPerSecond <= 0.0f) {
            return 0.0f;
        }
        refreshPresence(player);
        if (!MisakaDevicePresence.isPresent(player, device)) {
            return 0.0f;
        }
        if (device.presence() == MisakaComputePresence.HELD
                && !MisakaDevicePresence.isActivelyUsing(player, device)) {
            return 0.0f;
        }
        boolean neverConfigured = MisakaPlayerDeviceAllocations.get(player.serverLevel().getServer())
                .neverConfigured(player.getUUID());
        int effective = effectivePercent(player, deviceId);
        if (effective <= 0 && !neverConfigured) {
            return 0.0f;
        }

        if (effective <= 0) {
            refreshPresence(player);
            effective = effectivePercent(player, deviceId);
            if (effective <= 0) {
                return 0.0f;
            }
        }
        ensureActualWindow(player);
        var touched = touchedThisTick.computeIfAbsent(player.getUUID(), ignored -> ConcurrentHashMap.newKeySet());
        if (!touched.add(deviceId)) {
            return 0.0f;
        }
        float want = mskPerSecond / MisakaComputeContribution.SETTLE_INTERVAL_TICKS;
        if (!(want > EPS)) {
            return 0.0f;
        }
        UUID uuid = player.getUUID();
        pendingPoolStart.computeIfAbsent(uuid, ignored -> actualRemaining.getOrDefault(uuid, 0.0f));
        pendingCalls.computeIfAbsent(uuid, ignored -> new LinkedHashMap<>()).put(deviceId, want);
        flushPendingCalls(player);
        return grantedThisTick.getOrDefault(uuid, Map.of()).getOrDefault(deviceId, 0.0f);
    }

    private void ensureActualWindow(ServerPlayer player) {
        UUID uuid = player.getUUID();
        float budget = budgetMskPerSec.getOrDefault(uuid, 0.0f);
        if (!(budget > EPS)) {
            return;
        }
        if (!actualRemaining.containsKey(uuid) && !forceReserved.containsKey(uuid)) {
            openWindow(player);
            return;
        }
        reconcileActualPool(player);
    }

    public void reopenWindow(@Nullable ServerPlayer player) {
        if (player == null) {
            return;
        }
        UUID uuid = player.getUUID();
        flushPendingCalls(player);
        clearRequests(uuid);
        clearWindow(uuid);
        refreshPresence(player);
        openWindow(player);
    }

    public float grantedThisTick(@Nullable ServerPlayer player, @Nullable ResourceLocation deviceId) {
        if (player == null || deviceId == null) {
            return 0.0f;
        }
        return grantedThisTick.getOrDefault(player.getUUID(), Map.of()).getOrDefault(deviceId, 0.0f);
    }

    private void flushPendingCalls(ServerPlayer player) {
        UUID uuid = player.getUUID();
        var pending = pendingCalls.get(uuid);
        if (pending == null || pending.isEmpty()) {
            return;
        }
        float pool = pendingPoolStart.getOrDefault(uuid, actualRemaining.getOrDefault(uuid, 0.0f));
        var calls = new ArrayList<MisakaComputeWindowMath.Call>(pending.size());
        for (var entry : pending.entrySet()) {
            calls.add(new MisakaComputeWindowMath.Call(
                    entry.getKey(),
                    entry.getValue(),
                    Math.max(0, effectivePercent(player, entry.getKey()))
            ));
        }
        var grants = MisakaComputeWindowMath.flushActualCalls(pool, calls);
        float used = MisakaComputeWindowMath.totalGranted(grants);
        actualRemaining.put(uuid, Math.max(0.0f, pool - used));
        var grantMap = new HashMap<ResourceLocation, Float>();
        for (var grant : grants) {
            grantMap.put(grant.id(), grant.amount());
        }
        grantedThisTick.put(uuid, grantMap);

    }

    void commitActualBurn(ServerPlayer player) {
        UUID uuid = player.getUUID();
        float total = 0.0f;
        var grants = grantedThisTick.get(uuid);
        if (grants != null) {
            for (float amount : grants.values()) {
                total += Math.max(0.0f, amount);
            }
        }
        if (total > EPS) {
            MisakaComputeUsageTracker.addChargeUsage(uuid, total);
        }
    }

    private void notifyFinalGrants(ServerPlayer player) {
        var uuid = player.getUUID();
        var grants = grantedThisTick.get(uuid);
        if (grants == null || grants.isEmpty() || server == null) return;
        int tick = server.getTickCount();
        var network = budgetNetwork.getOrDefault(uuid, NO_NETWORK);
        long revision = allocationRevision.getOrDefault(uuid, 0L);
        for (var entry : grants.entrySet()) {
            var device = MisakaComputeDevices.get(entry.getKey());
            if (device == null || device.finalGrantListener() == null) continue;
            var receipt = new FinalGrant(network, revision, tick, entry.getValue());
            deliver(device, () -> device.finalGrantListener().accept(player, receipt));
        }
    }

    @Override
    public Snapshot snapshot(ServerPlayer player, UUID network, ResourceLocation deviceId) {
        if (server == null || player.serverLevel().getServer() != server || NO_NETWORK.equals(network)) {
            return Snapshot.DENIED;
        }
        var governance = MisakaNetworkGovernance.get(server);
        boolean integrated = governance.hasEverIntegrated(network);
        boolean access = governance.hasPermission(player, network, MisakaNetworkPermission.ACCESS);
        if (!access && (integrated || !governance.hasEmptyAdminList(network))) return Snapshot.DENIED;
        var index = MisakaComputeIndex.get(server);
        index.rebuildIfDirty(server);
        var counts = index.contributors(network);
        var uuid = player.getUUID();
        var selected = MisakaActiveNetworkData.get(server).getActive(uuid).orElse(NO_NETWORK);
        var funding = budgetNetwork.getOrDefault(uuid, NO_NETWORK);
        boolean funded = network.equals(funding);
        return new Snapshot(selected, funding, allocationRevision.getOrDefault(uuid, 0L), true,
                governance.hasPermission(player, network, MisakaNetworkPermission.ADMIN),
                integrated, counts.controllerActive(), counts.active(), index.networkSisterCount(network),
                counts.starving(), counts.incapacitated(), counts.uncovered(), index.supply(network),
                MisakaNetworkAllocations.get(server).playerPercent(network, uuid),
                funded ? playerBudgetMskPerSecond(player) : 0.0f,
                funded ? effectivePercent(player, deviceId) : 0);
    }

    @Override
    public boolean trySelectNetwork(ServerPlayer player, UUID network) {
        if (server == null || player.serverLevel().getServer() != server || NO_NETWORK.equals(network)
                || reentrantOnCompute.get()) return false;
        var governance = MisakaNetworkGovernance.get(server);
        if (!governance.hasPermission(player, network, MisakaNetworkPermission.ACCESS)
                || !MisakaNetworkCoverage.canUseMisakaService(player.serverLevel(), network, player.blockPosition())) {
            return false;
        }
        return MisakaActiveNetworkData.get(server).trySetActive(player, network, server.overworld().getGameTime());
    }

    @Override
    public float playerBudgetMskPerSecond(@Nullable ServerPlayer player) {
        if (player == null) {
            return 0.0f;
        }
        return budgetMskPerSec.getOrDefault(player.getUUID(), 0.0f);
    }

    @Override
    public int effectivePercent(@Nullable ServerPlayer player, @Nullable ResourceLocation deviceId) {
        if (player == null || deviceId == null) {
            return 0;
        }
        var map = effectiveByPlayer.get(player.getUUID());
        if (map == null) {
            return 0;
        }
        return map.getOrDefault(deviceId, 0);
    }

    @Override
    public int lastPercent(@Nullable ServerPlayer player, @Nullable ResourceLocation deviceId) {
        if (player == null || deviceId == null || server == null) {
            return 0;
        }
        return MisakaPlayerDeviceAllocations.get(server).lastPercent(player.getUUID(), deviceId);
    }

    @Override
    public int remainingPercentSlots(@Nullable ServerPlayer player) {
        if (player == null) {
            return 100;
        }
        int sum = 0;
        var map = effectiveByPlayer.get(player.getUUID());
        if (map != null) {
            for (int value : map.values()) {
                sum += Math.max(0, value);
            }
        }
        return Math.max(0, 100 - sum);
    }

    @Override
    public float cpPerMsk(MinecraftServer server) {
        return MisakaComputeContribution.cpPerMsk(server);
    }

    public Map<ResourceLocation, Integer> effectiveSnapshot(@Nullable ServerPlayer player) {
        if (player == null) {
            return Map.of();
        }
        var map = effectiveByPlayer.get(player.getUUID());
        return map == null ? Map.of() : Map.copyOf(map);
    }

    public void setDeviceAllocations(@Nullable ServerPlayer player, Map<ResourceLocation, Integer> percents) {
        if (player == null || server == null) {
            return;
        }
        MisakaPlayerDeviceAllocations.get(server).setLastPercents(player.getUUID(), percents);
        var present = MisakaDevicePresence.presentDevices(player);
        var next = new LinkedHashMap<ResourceLocation, Integer>();
        int sum = 0;
        for (var device : present) {
            int last = MisakaPlayerDeviceAllocations.get(server).lastPercent(player.getUUID(), device.id());
            if (last <= 0) {
                continue;
            }
            int value = Math.min(last, 100 - sum);
            if (value > 0) {
                next.put(device.id(), value);
                sum += value;
            }
        }
        effectiveByPlayer.put(player.getUUID(), next);
        previouslyPresent.put(player.getUUID(), new HashSet<>(next.keySet()));
        for (var device : present) {
            if (!next.containsKey(device.id())) {
                int last = MisakaPlayerDeviceAllocations.get(server).lastPercent(player.getUUID(), device.id());
                if (last > 0) {
                    player.displayClientMessage(Component.translatable(
                            "message.academy.misaka_device_quota_insufficient",
                            device.displayName(),
                            last,
                            100 - sum
                    ), true);
                }
            }
        }
        MisakaDeviceQuotaSync.sync(player);
        reopenWindow(player);
    }

    private void refreshPresence(ServerPlayer player) {
        if (server == null) {
            return;
        }
        UUID uuid = player.getUUID();
        var present = MisakaDevicePresence.presentDevices(player);
        var presentIds = new HashSet<ResourceLocation>();
        for (var device : present) {
            presentIds.add(device.id());
        }
        var prev = previouslyPresent.getOrDefault(uuid, Set.of());
        var stored = MisakaPlayerDeviceAllocations.get(server);
        boolean syncNeeded = false;

        if (stored.neverConfigured(uuid)) {
            var next = equalSplit(present);
            effectiveByPlayer.put(uuid, next);
            previouslyPresent.put(uuid, presentIds);
            return;
        }

        var current = new LinkedHashMap<>(effectiveByPlayer.getOrDefault(uuid, Map.of()));
        current.keySet().removeIf(id -> !presentIds.contains(id));

        for (var device : present) {
            ResourceLocation id = device.id();
            if (prev.contains(id)) {
                continue;
            }
            int last = stored.lastPercent(uuid, id);
            if (last <= 0) {
                current.putIfAbsent(id, 0);
                continue;
            }
            int others = sumExcept(current, id);
            if (others + last <= 100) {
                current.put(id, last);
            } else {
                current.put(id, 0);
                player.displayClientMessage(Component.translatable(
                        "message.academy.misaka_device_quota_insufficient",
                        device.displayName(),
                        last,
                        Math.max(0, 100 - others)
                ), true);
                syncNeeded = true;
            }
        }

        for (var device : present) {
            ResourceLocation id = device.id();
            if (!current.containsKey(id)) {
                current.put(id, 0);
            }
        }

        effectiveByPlayer.put(uuid, current);
        previouslyPresent.put(uuid, presentIds);
        if (syncNeeded) {
            MisakaDeviceQuotaSync.sync(player);
        }
    }

    private void reconcileActualPool(ServerPlayer player) {
        UUID uuid = player.getUUID();
        float budget = budgetMskPerSec.getOrDefault(uuid, 0.0f);
        if (!(budget > EPS)) {
            return;
        }
        float expectedActual = 0.0f;
        var expectedForce = new HashMap<ResourceLocation, Float>();
        for (var device : MisakaDevicePresence.presentDevices(player)) {
            int percent = effectivePercent(player, device.id());
            if (percent <= 0) {
                continue;
            }
            float share = budget * (percent / 100.0f);
            if (!(share > 0.0f)) {
                continue;
            }
            if (device.spendMode() == MisakaComputeSpendMode.FORCE) {
                expectedForce.put(device.id(), share);
            } else {
                expectedActual += share;
            }
        }
        float opened = actualShareAtOpen.getOrDefault(uuid, 0.0f);
        if (expectedActual > opened + EPS) {
            float delta = expectedActual - opened;
            actualRemaining.merge(uuid, delta, Float::sum);
            actualShareAtOpen.put(uuid, expectedActual);
        }
        if (!expectedForce.isEmpty() || forceReserved.containsKey(uuid)) {
            forceReserved.put(uuid, expectedForce);
        }
        if (!actualRemaining.containsKey(uuid)) {
            actualRemaining.put(uuid, Math.max(0.0f, expectedActual - opened));
            actualShareAtOpen.putIfAbsent(uuid, expectedActual);
        }
    }

    private static Map<ResourceLocation, Integer> equalSplit(List<MisakaComputeDevice> present) {
        var next = new LinkedHashMap<ResourceLocation, Integer>();
        int n = present.size();
        if (n == 0) {
            return next;
        }
        int base = 100 / n;
        int rem = 100 - base * n;
        for (int i = 0; i < present.size(); i++) {
            int value = base + (i == 0 ? rem : 0);
            if (value > 0) {
                next.put(present.get(i).id(), value);
            }
        }
        return next;
    }

    private static int sumExcept(Map<ResourceLocation, Integer> map, ResourceLocation except) {
        int sum = 0;
        for (var entry : map.entrySet()) {
            if (entry.getKey().equals(except)) {
                continue;
            }
            sum += Math.max(0, entry.getValue());
        }
        return sum;
    }

    private void openWindow(ServerPlayer player) {
        UUID uuid = player.getUUID();
        allocationRevision.put(uuid, ++nextRevision);
        float budget = budgetMskPerSec.getOrDefault(uuid, 0.0f);
        var force = new HashMap<ResourceLocation, Float>();
        float actualSum = 0.0f;
        for (var device : MisakaDevicePresence.presentDevices(player)) {
            int percent = effectivePercent(player, device.id());
            if (percent <= 0) {
                continue;
            }
            float share = budget * (percent / 100.0f);
            if (!(share > 0.0f)) {
                continue;
            }
            if (device.spendMode() == MisakaComputeSpendMode.FORCE) {
                force.put(device.id(), share);
            } else {
                actualSum += share;
            }
        }
        forceReserved.put(uuid, force);
        actualRemaining.put(uuid, actualSum);
        actualShareAtOpen.put(uuid, actualSum);
    }

    private void closeWindow(ServerPlayer player) {
        UUID uuid = player.getUUID();
        float leftover = Math.max(0.0f, actualRemaining.getOrDefault(uuid, 0.0f));
        var reserved = forceReserved.getOrDefault(uuid, Map.of());
        var forces = new ArrayList<MisakaComputeDevice>();
        for (var device : MisakaDevicePresence.presentDevices(player)) {
            if (device.spendMode() == MisakaComputeSpendMode.FORCE && reserved.containsKey(device.id())) {
                forces.add(device);
            }
        }
        int weightSum = 0;
        for (var device : forces) {
            weightSum += Math.max(0, effectivePercent(player, device.id()));
        }
        for (var device : forces) {
            float base = reserved.getOrDefault(device.id(), 0.0f);
            float total = MisakaComputeWindowMath.forceDelivery(
                    base,
                    leftover,
                    effectivePercent(player, device.id()),
                    weightSum
            );
            if (!(total > EPS)) {
                continue;
            }
            deliver(device, () -> device.deliverForce(player, total));
            MisakaComputeUsageTracker.addChargeUsage(player.getUUID(), total);
        }
        clearWindow(uuid);
    }

    private void deliver(MisakaComputeDevice device, Runnable callback) {
        reentrantOnCompute.set(true);
        try {
            callback.run();
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError) {
                throw (VirtualMachineError) t;
            }
            long tick = server == null ? 0L : server.getTickCount();
            Long last = lastErrorLogTick.get(device.id());
            if (last == null || tick / MisakaComputeContribution.SETTLE_INTERVAL_TICKS
                    != last / MisakaComputeContribution.SETTLE_INTERVAL_TICKS) {
                lastErrorLogTick.put(device.id(), tick);
                AcademyCraft.getLogger().warn(
                        "Misaka device {} settlement callback failed: {}",
                        device.id(),
                        t.toString()
                );
            }
        } finally {
            reentrantOnCompute.set(false);
        }
    }
}
