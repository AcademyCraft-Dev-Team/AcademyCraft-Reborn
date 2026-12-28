package org.academy.internal.common.ability.teleport.chunk;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChunkLeapSelectionTest {
    private static final ResourceKey<Level> OVERWORLD =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:overworld"));
    private static final ResourceKey<Level> NETHER =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:the_nether"));

    @Test
    void aRectangleSelectionCoversEveryCell() {
        var selection = ChunkLeapSelection.rectangle(OVERWORLD, new ChunkPos(10, 20), new ChunkPos(12, 21));
        assertEquals(6, selection.count());
        assertEquals(10, selection.originChunkX());
        assertEquals(20, selection.originChunkZ());
        assertTrue(selection.chunks().contains(new ChunkPos(12, 21)));
    }

    @Test
    void anArbitrarySelectionIsNormalisedToItsTopLeftCorner() {
        var selection = ChunkLeapSelection.of(OVERWORLD,
                List.of(new ChunkPos(50, 60), new ChunkPos(48, 60), new ChunkPos(50, 55)));
        assertNotNull(selection);
        assertEquals(48, selection.originChunkX());
        assertEquals(55, selection.originChunkZ());
        assertEquals(3, selection.count());
        for (var offset : selection.offsets()) {
            assertTrue(offset.dx() >= 0 && offset.dz() >= 0);
        }
    }

    @Test
    void reanchoringReusesTheOffsetsSoTheTargetMatchesTheSourceExactly() {
        var source = ChunkLeapSelection.of(OVERWORLD, List.of(
                new ChunkPos(0, 0), new ChunkPos(4, 0), new ChunkPos(4, 4)));
        assertNotNull(source);
        var target = source.anchoredAt(NETHER, new ChunkPos(-100, 300));
        assertEquals(source.offsets(), target.offsets(), "the shape must be identical");
        assertEquals(source.count(), target.count());
        assertEquals(NETHER, target.dimension());
        assertEquals(new ChunkPos(-100, 300), target.chunkAt(0));
        assertEquals(new ChunkPos(-96, 304), target.chunkAt(2));
    }

    @Test
    void duplicatesCollapse() {
        var selection = ChunkLeapSelection.of(OVERWORLD,
                List.of(new ChunkPos(1, 1), new ChunkPos(1, 1), new ChunkPos(2, 1)));
        assertNotNull(selection);
        assertEquals(2, selection.count());
    }

    @Test
    void anEmptySequenceYieldsNoSelection() {
        assertNull(ChunkLeapSelection.of(OVERWORLD, List.of()));
    }

    @Test
    void boundingBoxIsReportedSeparatelyFromTheSelection() {
        var lShape = ChunkLeapSelection.of(OVERWORLD, List.of(
                new ChunkPos(0, 0), new ChunkPos(0, 1), new ChunkPos(1, 1)));
        assertNotNull(lShape);
        assertEquals(3, lShape.count());
        var bounds = lShape.bounds();
        assertNotNull(bounds);
        assertEquals(4, bounds.chunkCount());
    }

    @Test
    void aSelectionSpanningBeyondTheOffsetLimitDropsTheFarChunks() {
        var selection = ChunkLeapSelection.of(OVERWORLD, List.of(
                new ChunkPos(0, 0), new ChunkPos(ChunkLeapSelection.MAX_OFFSET + 5, 0)));
        assertNotNull(selection);
        assertEquals(1, selection.count(), "the unrepresentable chunk must be dropped, not wrapped");
    }

    @Test
    void aSingleChunkSelectionIsJustAnOffset() {
        var selection = ChunkLeapSelection.single(OVERWORLD, new ChunkPos(7, -9));
        assertEquals(1, selection.count());
        assertEquals(new ChunkPos(7, -9), selection.chunkAt(0));
    }
}
