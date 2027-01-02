package org.academy.internal.common.ability.teleport.map;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion;
import org.jspecify.annotations.Nullable;
import java.util.*;

public final class ChunkMapClientState {
    private static final Map<String, DimensionMap> MAPS = bounded(3);
    private static final List<Listener> LISTENERS = new ArrayList<>();
    private static final List<SwapResult> PENDING_SWAPS = new ArrayList<>();
    private static final List<TeleportResult> PENDING_TELEPORTS = new ArrayList<>();
    private static final Map<UUID, PreloadProgress> PRELOAD_PROGRESS = new HashMap<>();
    private static final List<ChunkLeapPackets.TilesPacket> TILE_PATCHES = new ArrayList<>();
    private static final Map<String, ChunkLeapPackets.InspectResultPacket> INSPECTIONS = bounded(128);
    private static volatile int activeEpoch;
    private static volatile String activeDimension = "";
    private static @Nullable UUID swap;
    private static @Nullable UUID teleport;
    private static boolean resync;

    private ChunkMapClientState() {
    }

    private static <K, V> Map<K, V> bounded(int capacity) {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > capacity;
            }
        };
    }

    public static void addListener(Listener listener) {
        synchronized (LISTENERS) {
            if (!LISTENERS.contains(listener)) LISTENERS.add(listener);
        }
    }

    public static void removeListener(Listener listener) {
        synchronized (LISTENERS) {
            LISTENERS.remove(listener);
        }
    }

    public static void openView(ResourceKey<Level> dimension, int epoch, Listener listener) {
        clear();
        beginView(dimension, epoch);
        addListener(listener);
    }

    public static void beginView(ResourceKey<Level> dimension, int epoch) {
        activeDimension = dimension.location().toString();
        activeEpoch = epoch;
        map(activeDimension).resetView();
        synchronized (TILE_PATCHES) {
            TILE_PATCHES.clear();
            resync = true;
        }
        synchronized (INSPECTIONS) {
            INSPECTIONS.clear();
        }
    }

    public static boolean isActive(String dimension, int epoch) {
        return activeEpoch == epoch && !activeDimension.isEmpty() && activeDimension.equals(dimension);
    }

    public static void endView(int epoch) {
        if (epoch == activeEpoch) clear();
    }

    public static boolean takeResync() {
        synchronized (TILE_PATCHES) {
            var needed = resync;
            resync = false;
            return needed;
        }
    }

    public static DimensionMap map(String dimensionId) {
        synchronized (MAPS) {
            return MAPS.computeIfAbsent(dimensionId, ignored -> new DimensionMap());
        }
    }

    public static void acceptTiles(ChunkLeapPackets.TilesPacket packet) {
        if (!isActive(packet.dimensionId(), packet.epoch())) return;
        var map = map(packet.dimensionId());
        synchronized (map) {
            for (var tile : packet.tiles()) {
                map.tiles.put(ChunkPos.asLong(tile.chunkX(), tile.chunkZ()), tile.texels());
            }
        }
        synchronized (TILE_PATCHES) {
            if (TILE_PATCHES.size() < 64) {
                TILE_PATCHES.add(packet);
            } else resync = true;
        }
        notifyListeners();
    }

    public static List<ChunkLeapPackets.TilesPacket> drainTilePatches() {
        synchronized (TILE_PATCHES) {
            if (TILE_PATCHES.isEmpty()) return List.of();
            var copy = List.copyOf(TILE_PATCHES);
            TILE_PATCHES.clear();
            return copy;
        }
    }

    public static void acceptEntities(ChunkLeapPackets.EntitiesPacket packet) {
        if (!isActive(packet.dimensionId(), packet.epoch())) return;
        var map = map(packet.dimensionId());
        synchronized (map) {
            map.markers = List.copyOf(packet.markers());
        }
        notifyListeners();
    }

    public static void acceptViewStatus(ChunkLeapPackets.ViewStatusPacket packet) {
        if (!isActive(packet.dimensionId(), packet.epoch())) return;
        var map = map(packet.dimensionId());
        synchronized (map) {
            map.loaded = packet.loaded();
            map.total = packet.total();
        }
        notifyListeners();
    }

    public static void startSwap(UUID id) {
        if (swap != null) finish(swap);
        PENDING_SWAPS.clear();
        swap = id;
    }

    public static void startTeleport(UUID id) {
        if (teleport != null) finish(teleport);
        PENDING_TELEPORTS.clear();
        teleport = id;
    }

    public static void finish(UUID id) {
        PRELOAD_PROGRESS.remove(id);
        if (id.equals(swap)) swap = null;
        if (id.equals(teleport)) teleport = null;
        PENDING_SWAPS.removeIf(result -> id.equals(result.opId()));
        PENDING_TELEPORTS.removeIf(result -> id.equals(result.opId()));
    }

    public static void acceptPreloadStatus(ChunkLeapPackets.PreloadStatusPacket packet) {
        synchronized (PRELOAD_PROGRESS) {
            if (!packet.opId().equals(swap) && !packet.opId().equals(teleport)) return;
            PRELOAD_PROGRESS.put(packet.opId(), new PreloadProgress(
                    packet.opId(), packet.dimensionId(), packet.ready(), packet.loaded(), packet.total()));
        }
        notifyListeners();
    }

    public static @Nullable PreloadProgress preloadProgress(@Nullable UUID opId) {
        if (opId == null) return null;
        synchronized (PRELOAD_PROGRESS) {
            return PRELOAD_PROGRESS.get(opId);
        }
    }

    public static void acceptInspectResult(ChunkLeapPackets.InspectResultPacket packet) {
        if (!isActive(packet.dimensionId(), packet.epoch())) return;
        synchronized (INSPECTIONS) {
            INSPECTIONS.put(inspectKey(packet.dimensionId(), packet.chunkX(), packet.chunkZ()), packet);
        }
        notifyListeners();
    }

    public static ChunkLeapPackets.@Nullable InspectResultPacket inspection(String dimensionId, int chunkX, int chunkZ) {
        synchronized (INSPECTIONS) {
            return INSPECTIONS.get(inspectKey(dimensionId, chunkX, chunkZ));
        }
    }

    private static String inspectKey(String dimensionId, int chunkX, int chunkZ) {
        return dimensionId + ":" + chunkX + ":" + chunkZ;
    }

    public static void handleSwapResult(ChunkLeapPackets.SwapResultPacket packet) {
        if (!packet.opId().equals(swap)) return;
        finish(packet.opId());
        if (packet.success()) {
            INSPECTIONS.clear();
            synchronized (TILE_PATCHES) {
                TILE_PATCHES.clear();
                resync = true;
            }
            for (var region : packet.affected()) {
                DimensionMap affectedMap;
                synchronized (MAPS) {
                    affectedMap = MAPS.get(region.dimension().location().toString());
                }
                if (affectedMap == null) continue;
                synchronized (affectedMap) {
                    for (var x = region.minChunkX(); x <= region.maxChunkX(); x++) {
                        for (var z = region.minChunkZ(); z <= region.maxChunkZ(); z++) {
                            affectedMap.tiles.remove(ChunkPos.asLong(x, z));
                        }
                    }
                }
            }
        }
        synchronized (PENDING_SWAPS) {
            PENDING_SWAPS.add(new SwapResult(packet.opId(), packet.success(), packet.reasonKey(),
                    packet.affected()));
        }
        notifyListeners();
    }

    public static void handleTeleportResult(ChunkLeapPackets.TeleportResultPacket packet) {
        if (packet.opId() != null) {
            if (!packet.opId().equals(teleport)) return;
            finish(packet.opId());
        } else if (activeDimension.isEmpty()) return;
        synchronized (PENDING_TELEPORTS) {
            if (PENDING_TELEPORTS.size() >= 2) PENDING_TELEPORTS.removeFirst();
            PENDING_TELEPORTS.add(new TeleportResult(packet.opId(), packet.success(), packet.reasonKey()));
        }
        notifyListeners();
    }

    public static List<SwapResult> drainSwapResults() {
        synchronized (PENDING_SWAPS) {
            var copy = List.copyOf(PENDING_SWAPS);
            PENDING_SWAPS.clear();
            return copy;
        }
    }

    public static List<TeleportResult> drainTeleportResults() {
        synchronized (PENDING_TELEPORTS) {
            var copy = List.copyOf(PENDING_TELEPORTS);
            PENDING_TELEPORTS.clear();
            return copy;
        }
    }

    public static void invalidateDimension(String dimensionId) {
        var map = map(dimensionId);
        synchronized (map) {
            map.clear();
        }
        synchronized (TILE_PATCHES) {
            TILE_PATCHES.clear();
            resync = true;
        }
        notifyListeners();
    }

    public static void clear() {
        synchronized (MAPS) {
            MAPS.clear();
        }
        synchronized (PENDING_SWAPS) {
            PENDING_SWAPS.clear();
        }
        synchronized (PENDING_TELEPORTS) {
            PENDING_TELEPORTS.clear();
        }
        synchronized (TILE_PATCHES) {
            TILE_PATCHES.clear();
        }
        synchronized (INSPECTIONS) {
            INSPECTIONS.clear();
        }
        synchronized (LISTENERS) {
            LISTENERS.clear();
        }
        PRELOAD_PROGRESS.clear();
        swap = null;
        teleport = null;
        activeDimension = "";
        activeEpoch = 0;
        resync = false;
    }

    public static int missingTileCount(ResourceKey<Level> dimension, ChunkLeapRegion region) {
        var map = map(dimension.location().toString());
        var missing = 0;
        synchronized (map) {
            for (var x = region.minChunkX(); x <= region.maxChunkX(); x++) {
                for (var z = region.minChunkZ(); z <= region.maxChunkZ(); z++) {
                    if (!map.hasTile(x, z)) missing++;
                }
            }
        }
        return missing;
    }

    private static void notifyListeners() {
        List<Listener> snapshot;
        synchronized (LISTENERS) {
            snapshot = List.copyOf(LISTENERS);
        }
        for (var listener : snapshot) {
            listener.onMapDataChanged();
        }
    }

    public interface Listener {
        void onMapDataChanged();
    }

    public static final class DimensionMap {
        private final Map<Long, int[]> tiles = bounded(4096);
        private List<ChunkLeapPackets.Marker> markers = List.of();
        private int loaded;
        private int total;

        public synchronized int @Nullable [] tile(int chunkX, int chunkZ) {
            return tiles.get(ChunkPos.asLong(chunkX, chunkZ));
        }

        public synchronized boolean hasTile(int chunkX, int chunkZ) {
            return tiles.containsKey(ChunkPos.asLong(chunkX, chunkZ));
        }

        public synchronized int loaded() {
            return loaded;
        }

        public synchronized int total() {
            return total;
        }

        public synchronized List<ChunkLeapPackets.Marker> markers() {
            return markers;
        }

        private synchronized void resetView() {
            markers = List.of();
            loaded = total = 0;
        }

        public synchronized void clear() {
            tiles.clear();
            resetView();
        }
    }

    public record SwapResult(UUID opId, boolean success, String reasonKey,
                             List<ChunkLeapRegion> affected) {
    }

    public record TeleportResult(@Nullable UUID opId, boolean success, String reasonKey) {
    }

    public record PreloadProgress(UUID opId, String dimensionId, boolean ready,
                                  int loaded, int total) {
        public float fraction() {
            return total <= 0 ? (ready ? 1f : 0f) : Math.min(1f, loaded / (float) total);
        }
    }
}
