package org.academy.internal.common.ability.accelerator.movement;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KineticLiftSelectionTest {
    @Test
    void openEndIslandRetainsItsFullDepthAndLift() {
        var seed = new BlockPos(0, 64, 0);
        var island = List.of(seed, seed.below(), seed.below(2), seed.east());
        var selection = KineticLiftSelection.fit(island, seed, 3, island::contains);
        assertEquals(3.0, selection.height());
        assertEquals(island, selection.positions());
    }

    @Test
    void lowCeilingLeavesAThinThrowableLayerWithoutTakingTheRoof() {
        var seed = new BlockPos(0, -45, 0);
        var cave = List.of(seed, seed.below(), seed.below(2), seed.east(), seed.above(3), seed.east().above(3));
        var selection = KineticLiftSelection.fit(cave, seed, 7, cave::contains);
        assertEquals(1.75, selection.height());
        assertEquals(List.of(seed, seed.east()), selection.positions());
    }

    @Test
    void blockedColumnDropsItsDependentsWithoutReducingTheRestOfTheLift() {
        var seed = BlockPos.ZERO;
        var side = seed.east();
        var candidates = List.of(seed, side.below(), side, seed.west(), side.east(), side.above(2));
        var solids = Set.of(side, side.above(2));
        var selection = KineticLiftSelection.fit(candidates, seed, 5, solids::contains);
        assertEquals(5.0, selection.height());
        assertEquals(List.of(seed, seed.west()), selection.positions());
    }

    @Test
    void usesTheTopOfTheSeedStackAndRejectsACompletelyBlockedSeed() {
        var seed = BlockPos.ZERO;
        var candidates = List.of(seed, seed.above());
        var solids = Set.of(seed.above(), seed.above(4));
        var selection = KineticLiftSelection.fit(candidates, seed, 3, solids::contains);
        assertEquals(1.75, selection.height());
        assertEquals(candidates, selection.positions());
        assertTrue(KineticLiftSelection.fit(candidates, seed, 3, seed.above(2)::equals).positions().isEmpty());
    }
}
