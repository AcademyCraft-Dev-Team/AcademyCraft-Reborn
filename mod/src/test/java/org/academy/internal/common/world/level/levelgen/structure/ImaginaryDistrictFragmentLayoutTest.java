package org.academy.internal.common.world.level.levelgen.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ImaginaryDistrictFragmentLayoutTest {
    @Test
    void isConnectedAndPreservesTheCoreAcrossSeeds() {
        for (long seed = -64; seed < 64; seed++) {
            var layout = new ImaginaryDistrictFragmentLayout(seed);
            var second = new ImaginaryDistrictFragmentLayout(seed);
            var columns = new HashSet<BlockPos>();
            int deepCells = 0;
            int fringe = ImaginaryDistrictFragmentLayout.FRINGE;
            int size = ImaginaryDistrictFragmentLayout.CORE_SIZE;
            for (int x = -fringe; x < size + fringe; x++) {
                for (int z = -fringe; z < size + fringe; z++) {
                    assertEquals(layout.includes(x, z), second.includes(x, z));
                    boolean core = x >= 0 && x < size && z >= 0 && z < size;
                    if (core) assertTrue(layout.includes(x, z));
                    if (!layout.includes(x, z)) continue;
                    columns.add(new BlockPos(x, 0, z));
                    assertTrue(layout.clearance(x, z) >= (core ? 7 : 4));
                    assertTrue(layout.clearance(x, z) <= ImaginaryDistrictFragmentLayout.MAX_CLEARANCE);
                    int depth = layout.poolDepth(x, z);
                    assertEquals(depth, second.poolDepth(x, z));
                    if (depth > 0) assertTrue(x >= 2 && z >= 2 && x <= 13 && z <= 13);
                    if (depth == 2) deepCells++;
                    if (x == 8 || z == 8) assertEquals(0, depth);
                }
            }
            assertTrue(deepCells >= 2 && deepCells <= 4);
            assertEquals(columns, flood(columns));
        }
    }

    @Test
    void translatesBoundsAcrossNegativeChunkCoordinates() {
        var origin = new BlockPos(-16, -37, -32);
        var bounds = ImaginaryDistrictFragmentLayout.bounds(origin);
        assertEquals(-24, bounds.minX());
        assertEquals(-39, bounds.minY());
        assertEquals(-40, bounds.minZ());
        assertEquals(7, bounds.maxX());
        assertEquals(-28, bounds.maxY());
        assertEquals(-9, bounds.maxZ());
    }

    private static Set<BlockPos> flood(Set<BlockPos> columns) {
        var reached = new HashSet<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        queue.add(BlockPos.ZERO);
        reached.add(BlockPos.ZERO);
        while (!queue.isEmpty()) {
            var current = queue.removeFirst();
            for (var side : Direction.Plane.HORIZONTAL) {
                var neighbor = current.relative(side);
                if (columns.contains(neighbor) && reached.add(neighbor)) queue.addLast(neighbor);
            }
        }
        return reached;
    }
}
