package org.academy.internal.common.world.entity.ability;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class BeetleFiringPositionsTest {
    @Test
    void skipsOccludedThreatsWithoutReorderingVisibleOnes() {
        var ranked = List.of("behind wall", "visible guard", "visible focus");
        assertEquals("visible guard", BeetleFiringPositions.firstClear(ranked, 0, name -> name.startsWith("visible")));
        assertNull(BeetleFiringPositions.firstClear(ranked, 0, _ -> false));
        assertNull(BeetleFiringPositions.firstClear(List.of(), 0, _ -> fail("Empty scan performed a raycast")));
    }

    @Test
    void crowdedScansBoundRaycastsWithoutStarvingLowerRankedTargets() {
        var ranked = IntStream.range(0, 97).boxed().toList();
        var tested = new HashSet<Integer>();
        for (int scan = 0; scan < 16; scan++) {
            var current = new HashSet<Integer>();
            assertNull(BeetleFiringPositions.firstClear(ranked, scan, id -> {
                assertTrue(current.add(id));
                return false;
            }));
            assertTrue(current.size() <= 12);
            assertTrue(current.contains(0));
            tested.addAll(current);
        }
        assertEquals(ranked.size(), tested.size());
    }

    @Test
    void detourGoalsIncludeBothFlanksAndFlightCanClimbOverCover() {
        var from = new Vec3(1.5, 12, 4.5);
        var target = new Vec3(11.5, 12, 4.5);
        var ground = BeetleFiringPositions.candidates(from, target, false);
        assertTrue(ground.contains(new BlockPos(1, 12, 1)));
        assertTrue(ground.contains(new BlockPos(1, 12, 7)));
        assertTrue(ground.stream().allMatch(pos -> pos.getY() == 12));
        var flight = BeetleFiringPositions.candidates(from, target, true);
        assertTrue(flight.containsAll(ground));
        assertTrue(flight.contains(new BlockPos(1, 15, 4)));
        assertTrue(flight.size() <= 11);
    }
}
