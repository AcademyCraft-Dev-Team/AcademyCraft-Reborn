package org.academy.internal.server.ability;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.server.ability.AbilitySync;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.jspecify.annotations.Nullable;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class SyncManager implements AbilitySync {
    private final Map<UUID, PendingSync> playerSyncQueueMap = new ConcurrentHashMap<>();
    private final List<Runnable> pendingTasks = new ArrayList<>();
    private volatile @Nullable MinecraftServerContext context;

    public SyncManager(MinecraftServerContext context) {
        this.context = context;
    }

    public synchronized void addTask(Runnable runnable) {
        if (context != null) pendingTasks.add(runnable);
    }

    public synchronized void halt() {
        playerSyncQueueMap.clear();
        pendingTasks.clear();
    }

    synchronized void close() {
        context = null;
        halt();
    }

    public void onPlayerLogin(ServerPlayer player) {
        registerPlayer(player.getUUID());
    }

    public void onPlayerLogout(ServerPlayer player) {
        unregisterPlayer(player.getUUID());
    }

    /**
     * Queues a sync only while the player is registered with this manager. Ability cleanup may
     * still mutate persistent data after the logout hook has removed that registration; those
     * late writes must remain valid without recreating an offline network queue.
     */
    public boolean schedulePlayerSync(@Nullable UUID uuid, @Nullable ResourceLocation syncType) {
        if (uuid == null || syncType == null) return false;
        return playerSyncQueueMap.computeIfPresent(uuid, (unused, syncQueue) -> {
            syncQueue.add(syncType);
            return syncQueue;
        }) != null;
    }

    synchronized void registerPlayer(@Nullable UUID uuid) {
        if (uuid != null && context != null) playerSyncQueueMap.put(uuid, new PendingSync());
    }

    void unregisterPlayer(@Nullable UUID uuid) {
        if (uuid != null) playerSyncQueueMap.remove(uuid);
    }

    @Nullable ServerPlayer getOnlinePlayer(UUID uuid) {
        var owner = context;
        return owner == null ? null : owner.getMinecraftServer().getPlayerList().getPlayer(uuid);
    }

    public void processPendingTasks() {
        List<Runnable> tasks;
        synchronized (this) {
            if (pendingTasks.isEmpty()) return;
            tasks = List.copyOf(pendingTasks);
            pendingTasks.clear();
        }
        for (var task : tasks) {
            if (context == null) break;
            task.run();
        }
    }

    public void tick(ServerPlayer player) {
        var owner = context;
        if (owner == null || owner.getMinecraftServer().isPaused()) return;

        var syncQueue = playerSyncQueueMap.get(player.getUUID());
        if (syncQueue == null) return;

        for (var identifier : syncQueue.drain()) {
            AbilitySystemServer.SubsystemRegistry.getHandler(identifier)
                    .ifPresent(subsystem -> subsystem.processSync(player));
        }
    }

    static final class PendingSync {
        private Set<ResourceLocation> types = new LinkedHashSet<>();

        synchronized void add(ResourceLocation type) {
            types.add(type);
        }

        synchronized Set<ResourceLocation> drain() {
            if (types.isEmpty()) return Set.of();
            var queued = types;
            types = new LinkedHashSet<>();
            return queued;
        }
    }
}
