package org.academy.internal.common.ability.teleport.map;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkMapViewServiceBoundTest {
    private static final ResourceKey<Level> OVERWORLD =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:overworld"));

    @Test
    void aRequestWithinTheViewDistanceIsUntouched() {
        var requested = ChunkLeapRegion.ofChunks(OVERWORLD, 0, 0, 12, 12);
        var bounded = ChunkMapViewService.boundByViewDistance(12, requested);
        assertEquals(requested, bounded);
    }

    @Test
    void anOversizedRequestIsShrunkAroundItsCentre() {
        var requested = ChunkLeapRegion.ofChunks(OVERWORLD, 0, 0, 64, 64);
        var bounded = ChunkMapViewService.boundByViewDistance(10, requested);
        assertEquals(16, bounded.width());
        assertEquals(16, bounded.height());
        assertEquals(24, bounded.minChunkX());
        assertEquals(24, bounded.minChunkZ());
    }

    @Test
    void aLargerViewDistanceGivesAProportionallyLargerRegion() {
        var requested = ChunkLeapRegion.ofChunks(OVERWORLD, 0, 0, 64, 64);
        assertEquals(24, ChunkMapViewService.boundByViewDistance(24, requested).width());
    }

    @Test
    void aTinyViewDistanceStillGetsAUsableRegion() {
        var requested = ChunkLeapRegion.ofChunks(OVERWORLD, 0, 0, 64, 64);
        var bounded = ChunkMapViewService.boundByViewDistance(2, requested);
        assertTrue(bounded.width() >= 2, "should not collapse below a couple of chunks");
        assertTrue(bounded.chunkCount() < requested.chunkCount(), "but must stay far smaller");
    }

    @Test
    void boundingNeverExceedsTheRequestedArea() {
        for (var viewDistance = 2; viewDistance <= 32; viewDistance++) {
            var requested = ChunkLeapRegion.ofChunks(OVERWORLD, 0, 0, 64, 64);
            var bounded = ChunkMapViewService.boundByViewDistance(viewDistance, requested);
            assertTrue(bounded.chunkCount() <= requested.chunkCount(),
                    "viewDistance " + viewDistance + " must not enlarge the request");
            assertTrue(bounded.width() <= Math.max(viewDistance, 16),
                    "viewDistance " + viewDistance + " must bound the side");
        }
    }
}
