package org.academy.internal.server.time;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemporalBoundaryMathTest {
    @Test
    void catchesEnterAndExitInOneMove() {
        var start = new Vec3(-10, 0, 0);
        var delta = new Vec3(20, 0, 0);
        double entry = TemporalBoundaryMath.entry(start, delta, Vec3.ZERO, 2);
        var stop = start.add(delta.scale(entry));
        assertEquals(-2, stop.x, 1.0E-6);
        assertTrue(stop.lengthSqr() <= 4);
    }

    @Test
    void handlesTangentsAndMovingAway() {
        assertEquals(1, TemporalBoundaryMath.entry(new Vec3(-10, 2, 0), new Vec3(20, 0, 0), Vec3.ZERO, 2));
        assertEquals(1, TemporalBoundaryMath.entry(new Vec3(-10, 0, 0), new Vec3(-20, 0, 0), Vec3.ZERO, 2));
        assertEquals(0, TemporalBoundaryMath.entry(Vec3.ZERO, new Vec3(20, 0, 0), Vec3.ZERO, 2));
    }
}
