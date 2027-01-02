package org.academy.internal.common.sublevel;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructurePose;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SubLevelInteractionSpaceTest {
    @Test
    void localFacingTracksYawAcrossTranslations() {
        for (int degrees = -180; degrees <= 180; degrees += 15) {
            var pose = StructurePose.fromYawAroundPivot(new Vec3(7062.3, 100, -5387), degrees, new Vec3(3, 2, 1));
            for (var expected : Direction.Plane.HORIZONTAL) {
                var direction = new Vec3(expected.getStepX(), 0, expected.getStepZ());
                var local = pose.worldToLocalDirection(pose.localToWorldDirection(direction));
                assertEquals(expected, Direction.fromYRot(SubLevelInteractionSpace.localYaw(local, Vec3.ZERO)));
            }
        }
    }

    @Test
    void nearlyVerticalLookKeepsHorizontalReference() {
        assertEquals(Direction.WEST, Direction.fromYRot(SubLevelInteractionSpace.localYaw(
                new Vec3(1.0e-8, 1, 0), new Vec3(-1, 0, 0))));
        assertNull(SubLevelInteractionSpace.current());
    }
}
