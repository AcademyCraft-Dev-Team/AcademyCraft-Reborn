package org.academy.addon.client.mentalout;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RtsWorkBoxTest {
    @Test
    void aDraggedCornerKeepsTheAnchorPlaneAcrossNegativeCoordinatesAndOverhangs() {
        var from = new BlockPos(-1, -37, 8);
        assertEquals(new BlockPos(-3, -37, 10), RtsWorkBox.corner(from, new Vec3(-2.1, 94, 10.9), false));
        assertEquals(new BlockPos(-32, -37, 39), RtsWorkBox.corner(from, new Vec3(-500, 0, 300), false));
    }

    @Test
    void facesClampToVolumeAndBuildHeightWithoutMovingTheOppositeFace() {
        var flat = new RtsWorkBox(new BlockPos(-15, -63, 3), new BlockPos(16, -63, 34));
        var deep = flat.resize(Direction.UP, 100, -64, 320);
        assertEquals(flat.first(), deep.first());
        assertEquals(-60, deep.last().getY());
        assertEquals(deep, deep.resize(Direction.DOWN, 12, -64, 320));
        assertEquals(flat, deep.resize(Direction.UP, -20, -64, 320));
        assertEquals(-64, flat.resize(Direction.DOWN, 10, -64, 320).first().getY());
        assertEquals(-15, flat.resize(Direction.EAST, -90, -64, 320).last().getX());
        assertEquals(34, flat.resize(Direction.NORTH, -90, -64, 320).first().getZ());
    }

    @Test
    void anImportedOrderOutsideTheCurrentBuildLimitsCannotBeResizedIntoAnInvalidBox() {
        var wide = new RtsWorkBox(BlockPos.ZERO, new BlockPos(64, 0, 64));
        assertEquals(wide, wide.resize(Direction.UP, 1, -64, 320));
        var high = new RtsWorkBox(new BlockPos(0, 140, 0), new BlockPos(2, 141, 2));
        assertEquals(high, high.resize(Direction.UP, 1, 0, 128));
    }
}
