package org.academy.internal.common.ability.program;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerProgramTargetResolverTest {
    @Test
    void nearbyEntityQueriesUseSphericalRatherThanBoxDistance() {
        var center = Vec3.ZERO;

        assertTrue(ServerProgramTargetResolver.isWithinRadius(
                center, new Vec3(32.0, 0.0, 0.0), 32.0));
        assertFalse(ServerProgramTargetResolver.isWithinRadius(
                center, new Vec3(32.0, 0.0, 32.0), 32.0));
    }

    @Test
    void pointToPointRayUsesTheFullCategoryLengthButCannotExitTheCasterSphere() {
        var start = new Vec3(8, 0, 0);
        assertEquals(new Vec3(24, 0, 0),
                ServerProgramTargetResolver.rayEnd(Vec3.ZERO, start, new Vec3(1, 0, 0), 24, 24));
        assertEquals(new Vec3(-16, 0, 0),
                ServerProgramTargetResolver.rayEnd(Vec3.ZERO, start, new Vec3(-1, 0, 0), 24, 24));
        assertEquals(new Vec3(12, 0, 0),
                ServerProgramTargetResolver.rayEnd(Vec3.ZERO, start, new Vec3(1, 0, 0), 4, 24));
    }

    @Test
    void rejectsNonFiniteRadiusInputs() {
        assertFalse(ServerProgramTargetResolver.isWithinRadius(
                Vec3.ZERO, new Vec3(1.0, 0.0, 0.0), Double.NaN));
    }
}
