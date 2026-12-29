package org.academy.internal.common.ability.teleport.chunk;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@EventBusSubscriber
public final class ChunkTicketLeaseManager {

    private static final int VIEW_TICKET_BUDGET = 48;

    private static final int VIEW_REMOVE_BUDGET = 96;

    public static final int VIEW_LEASE_CAP = 1600;

    public static final int IMMEDIATE_LEASE_CAP = 1024;

    private static final Map<String, Lease> LEASES = new HashMap<>();
    private static final Map<String, EntityWait> ENTITY_WAITS = new HashMap<>();
    private static final int ENTITY_LOAD_TIMEOUT = 200;

    private static final Map<String, ViewLease> VIEW_LEASES = new HashMap<>();
    private static final Map<ChunkKey, Integer> REFS = new HashMap<>();

    public record Lease(ServerLevel level, List<ChunkPos> chunks, int radius, TicketType<ChunkPos> ticketType) {
        public Lease(ServerLevel level, List<ChunkPos> chunks, int radius) {
            this(level, chunks, radius, ChunkLeapTickets.MAP_VIEW);
        }
    }

    private static final class ViewLease {
        private final ServerLevel level;
        private @Nullable ChunkLeapRegion region;
        private final Set<Long> held = new HashSet<>();

        private ViewLease(ServerLevel level, ChunkLeapRegion region) {
            this.level = level;
            this.region = region;
        }
    }

    private record ChunkKey(Level level, long chunk, int radius, TicketType<ChunkPos> ticketType) {
    }

    private record EntityWait(Lease lease, int startTick, CompletableFuture<Void> ready) {
        boolean loaded() {
            for (var chunk : lease.chunks) {
                if (!lease.level.areEntitiesLoaded(chunk.toLong())) return false;
            }
            return true;
        }
    }

    private ChunkTicketLeaseManager() {
    }

    public static synchronized @Nullable Lease acquire(ServerLevel level, String owner, ChunkLeapRegion region) {
        return acquire(level, owner, region, 0);
    }

    public static synchronized @Nullable Lease acquire(ServerLevel level, String owner, ChunkLeapRegion region, int radius) {
        return acquire(level, owner, region, radius, ChunkLeapTickets.MAP_VIEW);
    }

    public static synchronized @Nullable Lease acquireSpatial(ServerLevel level, String owner, ChunkLeapRegion region) {
        return acquire(level, owner, region, 0, ChunkLeapTickets.SPATIAL_TRANSFER);
    }

    private static @Nullable Lease acquire(@Nullable ServerLevel level, @Nullable String owner, @Nullable ChunkLeapRegion region, int radius, TicketType<ChunkPos> type) {
        if (level == null || owner == null || owner.isBlank() || region == null) return null;
        var chunks = new ArrayList<ChunkPos>();
        for (var x = region.minChunkX(); x <= region.maxChunkX() && chunks.size() < IMMEDIATE_LEASE_CAP; x++) {
            for (var z = region.minChunkZ(); z <= region.maxChunkZ(); z++) {
                chunks.add(new ChunkPos(x, z));
                if (chunks.size() >= IMMEDIATE_LEASE_CAP) break;
            }
        }
        return acquireChunks(level, owner, chunks, radius, type);
    }

    private static Lease acquireChunks(ServerLevel level, String owner, List<ChunkPos> chunks, int radius, TicketType<ChunkPos> type) {
        release(owner);
        var safeRadius = Math.clamp(radius, 0, 2);
        for (var pos : chunks) {
            acquireTicket(level, pos, safeRadius, type);
        }
        var lease = new Lease(level, List.copyOf(chunks), safeRadius, type);
        LEASES.put(owner, lease);
        return lease;
    }

    static synchronized CompletableFuture<Void> loadSelection(ServerLevel level, String owner, ChunkLeapSelection selection) {
        var lease = acquireChunks(level, owner, selection.chunks(), 1, ChunkLeapTickets.MAP_VIEW);
        return load(owner, lease).thenCompose(ignored -> waitForEntities(owner, lease));
    }

    static synchronized boolean hasLease(String owner) {
        return LEASES.containsKey(owner);
    }

    private static synchronized CompletableFuture<Void> waitForEntities(String owner, Lease lease) {
        if (LEASES.get(owner) != lease) {
            return CompletableFuture.failedFuture(new IllegalStateException("Swap preload was released"));
        }
        var wait = new EntityWait(lease, lease.level.getServer().getTickCount(), new CompletableFuture<>());
        if (wait.loaded()) return CompletableFuture.completedFuture(null);
        ENTITY_WAITS.put(owner, wait);
        return wait.ready;
    }

    public static CompletableFuture<Void> acquireAndLoad(ServerLevel level, String owner, ChunkLeapRegion region) {
        return acquireAndLoad(level, owner, region, 1);
    }

    public static CompletableFuture<Void> acquireAndLoad(ServerLevel level, String owner, ChunkLeapRegion region, int radius) {
        return load(owner, acquire(level, owner, region, radius));
    }

    public static CompletableFuture<Void> acquireSpatialAndLoad(ServerLevel level, String owner, ChunkLeapRegion region) {
        return load(owner, acquireSpatial(level, owner, region));
    }

    private static CompletableFuture<Void> load(String owner, @Nullable Lease lease) {
        if (lease == null) return CompletableFuture.failedFuture(
                new IllegalArgumentException("Invalid chunk preload lease"));
        var level = lease.level;
        var futures = new CompletableFuture<?>[lease.chunks.size()];
        CompletableFuture<Void> loading;
        try {
            var source = level.getChunkSource();
            source.runDistanceManagerUpdates();
            for (var i = 0; i < lease.chunks.size(); i++) {
                var chunk = lease.chunks.get(i);
                var holder = source.chunkMap.getVisibleChunkIfPresent(chunk.toLong());
                if (holder == null) throw new IllegalStateException("No chunk scheduled for preload at " + chunk);
                futures[i] = source.chunkMap.getChunkRangeFuture(holder, lease.radius, distance -> ChunkStatus.FULL);
            }
            loading = awaitLoads(futures);
        } catch (RuntimeException exception) {
            loading = CompletableFuture.failedFuture(exception);
        }
        return loading.thenRunAsync(() -> {
            for (var pos : lease.chunks) {
                for (var dx = -lease.radius; dx <= lease.radius; dx++) {
                    for (var dz = -lease.radius; dz <= lease.radius; dz++) {
                        if (level.getChunkSource().getChunkNow(pos.x + dx, pos.z + dz) == null) {
                            throw new IllegalStateException("Chunk preload is not resident in "
                                    + level.dimension().location() + " at " + (pos.x + dx) + "," + (pos.z + dz));
                        }
                    }
                }
            }
        }, level.getServer()).whenCompleteAsync((ignored, failure) -> {
            if (failure != null) {
                synchronized (ChunkTicketLeaseManager.class) {

                    if (LEASES.get(owner) == lease) release(owner);
                }
            }
        }, level.getServer());
    }

    static CompletableFuture<Void> awaitLoads(CompletableFuture<?>... loads) {
        var checked = new CompletableFuture<?>[loads.length];
        for (var i = 0; i < loads.length; i++) {
            checked[i] = loads[i].thenAccept(result -> {
                if (result instanceof ChunkResult<?> chunkResult && !chunkResult.isSuccess()) {
                    throw new IllegalStateException("Chunk preload failed: " + chunkResult.getError());
                }
            });
        }
        return CompletableFuture.allOf(checked);
    }

    public static synchronized void release(String owner) {
        var wait = ENTITY_WAITS.remove(owner);
        if (wait != null) wait.ready.cancel(false);
        var lease = LEASES.remove(owner);
        if (lease == null) return;
        for (var pos : lease.chunks) {
            releaseTicket(lease.level, pos, lease.radius, lease.ticketType);
        }
    }

    public static synchronized void requestViewLease(@Nullable ServerLevel level, @Nullable String owner,
            @Nullable ChunkLeapRegion region) {
        if (level == null || owner == null || owner.isBlank() || region == null) return;
        var existing = VIEW_LEASES.get(owner);
        if (existing != null && existing.level == level) {
            existing.region = clampViewRegion(region);
            return;
        }

        VIEW_LEASES.put(owner, new ViewLease(level, clampViewRegion(region)));
    }

    public static synchronized void cancelViewLease(String owner) {
        var lease = VIEW_LEASES.get(owner);
        if (lease != null) lease.region = null;
    }

    private static ChunkLeapRegion clampViewRegion(ChunkLeapRegion region) {
        if (region.chunkCount() <= VIEW_LEASE_CAP) return region;

        var width = region.width();
        var height = region.height();
        while ((long) width * height > VIEW_LEASE_CAP) {
            if (width >= height && width > 1) width--;
            else if (height > 1) height--;
            else break;
        }
        return ChunkLeapRegion.ofChunks(region.dimension(),
                region.minChunkX() + (region.width() - width) / 2,
                region.minChunkZ() + (region.height() - height) / 2,
                width, height);
    }

    @SubscribeEvent
    public static synchronized void onServerTick(ServerTickEvent.Post event) {
        if (!ENTITY_WAITS.isEmpty()) {
            for (var owner : List.copyOf(ENTITY_WAITS.keySet())) {
                var wait = ENTITY_WAITS.get(owner);
                if (wait == null) continue;
                if (wait.loaded()) {
                    ENTITY_WAITS.remove(owner);
                    wait.ready.complete(null);
                } else if (event.getServer().getTickCount() - wait.startTick >= ENTITY_LOAD_TIMEOUT) {
                    ENTITY_WAITS.remove(owner);
                    release(owner);
                    wait.ready.completeExceptionally(new IllegalStateException("Timed out loading swap entities"));
                }
            }
        }
        drainViewLeases();
    }

    private static void drainViewLeases() {
        var additions = VIEW_TICKET_BUDGET;
        var removals = VIEW_REMOVE_BUDGET;
        var iterator = VIEW_LEASES.entrySet().iterator();
        while (iterator.hasNext() && (additions > 0 || removals > 0)) {
            var entry = iterator.next();
            var lease = entry.getValue();
            if (lease.level.getServer().isStopped()) {
                iterator.remove();
                continue;
            }
            var desired = new HashSet<Long>();
            if (lease.region != null) {
                for (var x = lease.region.minChunkX(); x <= lease.region.maxChunkX(); x++) {
                    for (var z = lease.region.minChunkZ(); z <= lease.region.maxChunkZ(); z++) {
                        desired.add(ChunkPos.asLong(x, z));
                    }
                }
            }

            for (var posLong : List.copyOf(lease.held)) {
                if (removals <= 0) break;
                if (desired.contains(posLong)) continue;
                releaseTicket(lease.level, new ChunkPos(posLong));
                lease.held.remove(posLong);
                removals--;
            }
            for (var posLong : desired) {
                if (additions <= 0) break;
                if (!lease.held.add(posLong)) continue;
                acquireTicket(lease.level, new ChunkPos(posLong));
                additions--;
            }

            if (lease.region == null && lease.held.isEmpty()) {
                iterator.remove();
            }
        }
    }

    private static void acquireTicket(ServerLevel level, ChunkPos pos) {
        acquireTicket(level, pos, 0, ChunkLeapTickets.MAP_VIEW);
    }

    private static void acquireTicket(ServerLevel level, ChunkPos pos, int radius, TicketType<ChunkPos> type) {
        var key = new ChunkKey(level, pos.toLong(), radius, type);
        var count = REFS.get(key);
        if (count == null) {
            level.getChunkSource().addRegionTicket(type, pos, radius, pos, type == ChunkLeapTickets.SPATIAL_TRANSFER);
            REFS.put(key, 1);
        } else {
            REFS.put(key, count + 1);
        }
    }

    private static void releaseTicket(ServerLevel level, ChunkPos pos) {
        releaseTicket(level, pos, 0, ChunkLeapTickets.MAP_VIEW);
    }

    private static void releaseTicket(ServerLevel level, ChunkPos pos, int radius, TicketType<ChunkPos> type) {
        var key = new ChunkKey(level, pos.toLong(), radius, type);
        var count = REFS.get(key);
        if (count == null) return;
        if (count > 1) {
            REFS.put(key, count - 1);
            return;
        }
        REFS.remove(key);
        level.getChunkSource().removeRegionTicket(type, pos, radius, pos, type == ChunkLeapTickets.SPATIAL_TRANSFER);
    }

    public static synchronized void releaseAll() {
        for (var owner : Set.copyOf(LEASES.keySet())) {
            release(owner);
        }
        LEASES.clear();

        for (var lease : VIEW_LEASES.values()) {
            for (var posLong : List.copyOf(lease.held)) {
                releaseTicket(lease.level, new ChunkPos(posLong));
                lease.held.remove(posLong);
            }
        }
        VIEW_LEASES.clear();
        REFS.clear();
    }

    public static String viewOwner(UUID player, ResourceKey<Level> dimension) {
        return "chunk_leap_view:" + player + ":" + dimension.location();
    }

    public static String preloadOwner(UUID player) {
        return "chunk_leap_preload:" + player;
    }
}
