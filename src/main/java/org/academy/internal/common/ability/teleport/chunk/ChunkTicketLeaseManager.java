package org.academy.internal.common.ability.teleport.chunk;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Reference-counted chunk loading leases backed by {@link ChunkLeapTickets#MAP_VIEW}.
 *
 * <p>Distinct from {@link TeleportChunkForceManager}: that helper uses {@code setChunkForced}, which
 * loads synchronously and is capped at 64 chunks per lease, and {@code TicketType.FORCED} persists
 * visited chunks to disk. Map exploration needs the opposite — many chunks, asynchronous loading,
 * no disk residue — so this manager uses a non-persistent, non-simulating ticket and reference counts
 * each chunk so overlapping views (two players, or a view plus a preload) do not fight.
 *
 * <p>Two acquisition paths. Swap preloads use {@link #acquireAndLoad}: immediate and future-bearing,
 * bounded by the swap cap, paid for by an explicit player action. Map views use
 * {@link #requestViewLease}: the desired rectangle is recorded and the tickets are added by a per-tick
 * budget, because a view can cover hundreds of chunks and adding that many distance-manager entries
 * in one server tick is exactly what stalls the server when the map opens.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ChunkTicketLeaseManager {
    /** Ticket additions per server tick across all view leases. */
    private static final int VIEW_TICKET_BUDGET = 48;
    /** Ticket removals per server tick across all view leases. */
    private static final int VIEW_REMOVE_BUDGET = 96;
    /** Hard ceiling on chunks held by a single view lease; must match the client view cap. */
    public static final int VIEW_LEASE_CAP = 1600;
    /** Hard ceiling on chunks held by a single immediate (swap preload) lease. */
    public static final int IMMEDIATE_LEASE_CAP = 1024;

    /** Immediate leases: whole set acquired up front, released as a unit. */
    private static final Map<String, Lease> LEASES = new HashMap<>();
    private static final Map<String, EntityWait> ENTITY_WAITS = new HashMap<>();
    private static final int ENTITY_LOAD_TIMEOUT = 200;
    /** Desired-but-maybe-not-yet-materialised view leases, drained on tick. */
    private static final Map<String, ViewLease> VIEW_LEASES = new HashMap<>();
    private static final Map<ChunkKey, Integer> REFS = new HashMap<>();

    /** A set of chunks kept loaded until the owning id is released or {@link #releaseAll()} runs. */
    public record Lease(ServerLevel level, List<ChunkPos> chunks, int radius, TicketType ticketType) {
        public Lease(ServerLevel level, List<ChunkPos> chunks, int radius) {
            this(level, chunks, radius, ChunkLeapTickets.MAP_VIEW.get());
        }
    }

    /** A view lease: the desired rectangle and the chunks this owner actually holds tickets for. */
    private static final class ViewLease {
        private final ServerLevel level;
        private @Nullable ChunkLeapRegion region;
        private final Set<Long> held = new HashSet<>();

        private ViewLease(ServerLevel level, ChunkLeapRegion region) {
            this.level = level;
            this.region = region;
        }
    }

    private record ChunkKey(Level level, long chunk, int radius, TicketType ticketType) {
    }

    private record EntityWait(Lease lease, int startTick, CompletableFuture<Void> ready) {
        boolean loaded() {
            for (var chunk : lease.chunks) {
                if (!lease.level.areEntitiesLoaded(chunk.pack())) return false;
            }
            return true;
        }
    }

    private ChunkTicketLeaseManager() {
    }

    // ---------------------------------------------------------------- immediate (swap preload)

    public static synchronized @Nullable Lease acquire(ServerLevel level, String owner, ChunkLeapRegion region) {
        return acquire(level, owner, region, 0);
    }

    /**
     * Keeps every chunk of {@code region} loaded until {@code owner} is released.
     *
     * @param radius extra ticket radius, so neighbours provide light and collision context
     */
    public static synchronized @Nullable Lease acquire(ServerLevel level, String owner, ChunkLeapRegion region, int radius) {
        return acquire(level, owner, region, radius, ChunkLeapTickets.MAP_VIEW.get());
    }

    public static synchronized @Nullable Lease acquireSpatial(ServerLevel level, String owner, ChunkLeapRegion region) {
        return acquire(level, owner, region, 0, ChunkLeapTickets.SPATIAL_TRANSFER.get());
    }

    private static @Nullable Lease acquire(ServerLevel level, String owner, ChunkLeapRegion region, int radius, TicketType type) {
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

    private static Lease acquireChunks(ServerLevel level, String owner, List<ChunkPos> chunks, int radius, TicketType type) {
        release(owner);
        var safeRadius = Math.max(0, Math.min(2, radius));
        for (var pos : chunks) {
            acquireTicket(level, pos, safeRadius, type);
        }
        var lease = new Lease(level, List.copyOf(chunks), safeRadius, type);
        LEASES.put(owner, lease);
        return lease;
    }

    /** Sparse selections only need tickets at their actual endpoints, not across the empty rectangle. */
    static synchronized CompletableFuture<Void> loadSelection(ServerLevel level, String owner, ChunkLeapSelection selection) {
        var lease = acquireChunks(level, owner, selection.chunks(), 1, ChunkLeapTickets.MAP_VIEW.get());
        return load(owner, lease).thenCompose(ignored -> waitForEntities(owner, lease));
    }

    static synchronized boolean hasLease(String owner) {
        return LEASES.containsKey(owner);
    }

    // FULL terrain and entity storage finish independently. Only selected chunks need entities.
    private static synchronized CompletableFuture<Void> waitForEntities(String owner, Lease lease) {
        if (LEASES.get(owner) != lease) {
            return CompletableFuture.failedFuture(new IllegalStateException("Swap preload was released"));
        }
        var wait = new EntityWait(lease, lease.level.getServer().getTickCount(), new CompletableFuture<>());
        if (wait.loaded()) return CompletableFuture.completedFuture(null);
        ENTITY_WAITS.put(owner, wait);
        return wait.ready;
    }

    /**
     * Acquires {@code owner} and returns a future that completes once every chunk of {@code region} is
     * at {@code ChunkStatus.FULL}, including the neighbour radius held for lighting and collision context.
     * Never blocks the server thread.
     */
    public static CompletableFuture<Void> acquireAndLoad(ServerLevel level, String owner, ChunkLeapRegion region) {
        return acquireAndLoad(level, owner, region, 1);
    }

    /** Allows bounded endpoint operations to request exactly their resident chunk footprint. */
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
            for (var i = 0; i < lease.chunks.size(); i++) {
                // Await the same radius ticket acquired above. Using radius zero here creates a second,
                // untracked NO_TIMEOUT ticket which release(owner) can never remove.
                futures[i] = level.getChunkSource()
                        .addTicketAndLoadWithRadius(lease.ticketType, lease.chunks.get(i), lease.radius);
            }
            loading = awaitLoads(futures);
        } catch (RuntimeException exception) {
            loading = CompletableFuture.failedFuture(exception);
        }
        return loading.thenRunAsync(() -> {
            for (var pos : lease.chunks) {
                for (var dx = -lease.radius; dx <= lease.radius; dx++) {
                    for (var dz = -lease.radius; dz <= lease.radius; dz++) {
                        if (level.getChunkSource().getChunkNow(pos.x() + dx, pos.z() + dz) == null) {
                            throw new IllegalStateException("Chunk preload is not resident in "
                                    + level.dimension().identifier() + " at " + (pos.x() + dx) + "," + (pos.z() + dz));
                        }
                    }
                }
            }
        }, level.getServer()).whenCompleteAsync((ignored, failure) -> {
            if (failure != null) {
                synchronized (ChunkTicketLeaseManager.class) {
                    // An older load must not release a replacement request's tickets.
                    if (LEASES.get(owner) == lease) release(owner);
                }
            }
        }, level.getServer());
    }

    /** A completed future can still contain an unloaded ChunkResult rather than loaded chunks. */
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

    // ---------------------------------------------------------------- budgeted (map view)

    /**
     * Records the desired view rectangle for {@code owner}. Tickets are materialised by
     * {@link #drainViewLeases()} over subsequent ticks; replacing the region (pan/zoom) or calling
     * {@link #cancelViewLease} converges without a spike.
     */
    public static synchronized void requestViewLease(ServerLevel level, String owner, ChunkLeapRegion region) {
        if (level == null || owner == null || owner.isBlank() || region == null) return;
        var existing = VIEW_LEASES.get(owner);
        if (existing != null && existing.level == level) {
            existing.region = clampViewRegion(region);
            return;
        }
        // Switching level: the old tickets are removed by the next drain pass.
        VIEW_LEASES.put(owner, new ViewLease(level, clampViewRegion(region)));
    }

    /** Drops the view lease for {@code owner}; removal itself is also budgeted. */
    public static synchronized void cancelViewLease(String owner) {
        var lease = VIEW_LEASES.get(owner);
        if (lease != null) lease.region = null;
    }

    private static ChunkLeapRegion clampViewRegion(ChunkLeapRegion region) {
        if (region.chunkCount() <= VIEW_LEASE_CAP) return region;
        // Shrink around the centre until the area fits.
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
                        desired.add(ChunkPos.pack(x, z));
                    }
                }
            }
            // Remove first so a panned-away view frees chunks for the new one in the same budget.
            for (var posLong : List.copyOf(lease.held)) {
                if (removals <= 0) break;
                if (desired.contains(posLong)) continue;
                releaseTicket(lease.level, ChunkPos.unpack(posLong), 0);
                lease.held.remove(posLong);
                removals--;
            }
            for (var posLong : desired) {
                if (additions <= 0) break;
                if (!lease.held.add(posLong)) continue;
                acquireTicket(lease.level, ChunkPos.unpack(posLong), 0);
                additions--;
            }
            // Cancelled and fully drained: forget the entry.
            if (lease.region == null && lease.held.isEmpty()) {
                iterator.remove();
            }
        }
    }

    // ---------------------------------------------------------------- shared bookkeeping

    private static void acquireTicket(ServerLevel level, ChunkPos pos, int radius) {
        acquireTicket(level, pos, radius, ChunkLeapTickets.MAP_VIEW.get());
    }

    private static void acquireTicket(ServerLevel level, ChunkPos pos, int radius, TicketType type) {
        var key = new ChunkKey(level, pos.pack(), radius, type);
        var count = REFS.get(key);
        if (count == null) {
            level.getChunkSource().addTicketWithRadius(type, pos, radius);
            REFS.put(key, 1);
        } else {
            REFS.put(key, count + 1);
        }
    }

    private static void releaseTicket(ServerLevel level, ChunkPos pos, int radius) {
        releaseTicket(level, pos, radius, ChunkLeapTickets.MAP_VIEW.get());
    }

    private static void releaseTicket(ServerLevel level, ChunkPos pos, int radius, TicketType type) {
        var key = new ChunkKey(level, pos.pack(), radius, type);
        var count = REFS.get(key);
        if (count == null) return;
        if (count > 1) {
            REFS.put(key, count - 1);
            return;
        }
        REFS.remove(key);
        level.getChunkSource().removeTicketWithRadius(type, pos, radius);
    }

    public static synchronized void releaseAll() {
        for (var owner : Set.copyOf(LEASES.keySet())) {
            release(owner);
        }
        LEASES.clear();
        // Shutdown path: drop every view ticket immediately, budget or not.
        for (var lease : VIEW_LEASES.values()) {
            for (var posLong : List.copyOf(lease.held)) {
                releaseTicket(lease.level, ChunkPos.unpack(posLong), 0);
                lease.held.remove(posLong);
            }
        }
        VIEW_LEASES.clear();
        REFS.clear();
    }

    public static String viewOwner(UUID player, ResourceKey<Level> dimension) {
        return "chunk_leap_view:" + player + ":" + dimension.identifier();
    }

    public static String preloadOwner(UUID player) {
        return "chunk_leap_preload:" + player;
    }
}
