package org.academy.internal.common.ability.teleport;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets.*;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion;
import org.academy.internal.common.ability.teleport.map.ChunkMapClientState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ChunkMapLifetimeTest {
    private static final String DIM = "minecraft:overworld";
    private static final ResourceKey<Level> OVERWORLD = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(DIM));

    @AfterEach
    void close() {
        ChunkMapClientState.clear();
    }

    @Test
    void resizeAndLateResults() {
        var calls = new AtomicInteger();
        ChunkMapClientState.Listener listener = calls::incrementAndGet;
        for (int i = 0; i < 5; i++) ChunkMapClientState.addListener(listener);
        ChunkMapClientState.beginView(OVERWORLD, 1);
        var old = UUID.randomUUID();
        var current = UUID.randomUUID();
        ChunkMapClientState.startSwap(old);
        ChunkMapClientState.startSwap(current);
        ChunkMapClientState.acceptPreloadStatus(new PreloadStatusPacket(old, DIM, true, 1, 1));
        ChunkMapClientState.acceptPreloadStatus(new PreloadStatusPacket(current, DIM, true, 1, 1));
        assertEquals(1, calls.get());
        assertNull(ChunkMapClientState.preloadProgress(old));
        assertTrue(ChunkMapClientState.preloadProgress(current).ready());
        ChunkMapClientState.handleSwapResult(new SwapResultPacket(current, false, "failure", List.of()));
        assertEquals(current, ChunkMapClientState.drainSwapResults().getFirst().opId());
        ChunkMapClientState.acceptPreloadStatus(new PreloadStatusPacket(current, DIM, true, 1, 1));
        assertNull(ChunkMapClientState.preloadProgress(current));
        ChunkMapClientState.removeListener(listener);
        ChunkMapClientState.beginView(OVERWORLD, 2);
        ChunkMapClientState.endView(1);
        ChunkMapClientState.acceptViewStatus(new ViewStatusPacket(DIM, 2, 1, 2));
        assertEquals(2, calls.get());
        assertEquals(1, ChunkMapClientState.map(DIM).loaded());
    }

    @Test
    void replacementBeforeOldScreenRemovalRevokesItsListenerAndOperations() {
        var old = UUID.randomUUID();
        var calls = new AtomicInteger();
        ChunkMapClientState.openView(OVERWORLD, 1, calls::incrementAndGet);
        ChunkMapClientState.startSwap(old);
        ChunkMapClientState.acceptPreloadStatus(new PreloadStatusPacket(old, DIM, true, 1, 1));
        assertEquals(1, calls.get());
        var current = new AtomicInteger();
        ChunkMapClientState.openView(OVERWORLD, 2, current::incrementAndGet);
        ChunkMapClientState.endView(1);
        ChunkMapClientState.handleSwapResult(new SwapResultPacket(old, false, "late", List.of()));
        assertNull(ChunkMapClientState.preloadProgress(old));
        assertTrue(ChunkMapClientState.drainSwapResults().isEmpty());
        var id = UUID.randomUUID();
        ChunkMapClientState.startSwap(id);
        ChunkMapClientState.handleSwapResult(new SwapResultPacket(id, true, "", List.of()));
        assertEquals(id, ChunkMapClientState.drainSwapResults().getFirst().opId());
        assertEquals(1, calls.get());
        assertEquals(1, current.get());
    }

    @Test
    void replacingAndCancellingAnOperationDiscardsOnlyItsOwnProgress() {
        ChunkMapClientState.beginView(OVERWORLD, 1);
        var swap = UUID.randomUUID();
        ChunkMapClientState.startSwap(swap);
        ChunkMapClientState.acceptPreloadStatus(new PreloadStatusPacket(swap, DIM, true, 2, 2));
        for (int i = 0; i < 1000; i++) {
            var id = UUID.randomUUID();
            ChunkMapClientState.startTeleport(id);
            var ready = new PreloadStatusPacket(id, DIM, true, 1, 1);
            ChunkMapClientState.acceptPreloadStatus(ready);
            assertNotNull(ChunkMapClientState.preloadProgress(id));
            if (i % 2 == 0) ChunkMapClientState.finish(id);
            else ChunkMapClientState.startTeleport(UUID.randomUUID());
            ChunkMapClientState.acceptPreloadStatus(ready);
            ChunkMapClientState.handleTeleportResult(new TeleportResultPacket(id, true, ""));
            assertNull(ChunkMapClientState.preloadProgress(id));
            assertTrue(ChunkMapClientState.drainTeleportResults().isEmpty());
        }
        assertNotNull(ChunkMapClientState.preloadProgress(swap));
        ChunkMapClientState.finish(swap);
        assertNull(ChunkMapClientState.preloadProgress(swap));
    }

    @Test
    void completedSwapInvalidatesQueuedPatchesAndInspectionsAndKeepsUnaffectedTiles() {
        ChunkMapClientState.beginView(OVERWORLD, 7);
        ChunkMapClientState.takeResync();
        ChunkMapClientState.acceptTiles(new TilesPacket(DIM, 7, List.of(
                new Tile(1, 0, new int[256]), new Tile(2, 0, new int[256]))));
        for (int x = 0; x <= 128; x++) {
            ChunkMapClientState.acceptInspectResult(new InspectResultPacket(DIM, 7, x, 0, false, null, 0, null, 0, List.of()));
        }
        assertNull(ChunkMapClientState.inspection(DIM, 0, 0));
        assertNotNull(ChunkMapClientState.inspection(DIM, 1, 0));
        var id = UUID.randomUUID();
        ChunkMapClientState.startSwap(id);
        ChunkMapClientState.handleSwapResult(new SwapResultPacket(id, true, "",
                List.of(ChunkLeapRegion.ofChunks(OVERWORLD, 1, 0, 1, 1))));
        assertTrue(ChunkMapClientState.takeResync());
        assertTrue(ChunkMapClientState.drainTilePatches().isEmpty());
        assertNull(ChunkMapClientState.inspection(DIM, 1, 0));
        assertFalse(ChunkMapClientState.map(DIM).hasTile(1, 0));
        assertTrue(ChunkMapClientState.map(DIM).hasTile(2, 0));
    }

    @Test
    void evictionRevisitAndOldEpoch() {
        ChunkMapClientState.beginView(OVERWORLD, 3);
        var map = ChunkMapClientState.map(DIM);
        for (int x = 0; x < 5000; x++) {
            ChunkMapClientState.acceptTiles(new TilesPacket(DIM, 3, List.of(new Tile(x, 0, new int[256]))));
        }
        assertFalse(map.hasTile(0, 0));
        assertTrue(map.hasTile(4999, 0));
        ChunkMapClientState.beginView(OVERWORLD, 4);
        ChunkMapClientState.acceptTiles(new TilesPacket(DIM, 3, List.of(new Tile(0, 0, new int[256]))));
        assertFalse(map.hasTile(0, 0));
        ChunkMapClientState.acceptTiles(new TilesPacket(DIM, 4, List.of(new Tile(0, 0, new int[256]))));
        assertTrue(map.hasTile(0, 0));
    }
}
