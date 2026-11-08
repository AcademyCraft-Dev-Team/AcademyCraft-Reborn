package org.academy.api.common.effect;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CutPlaneTest {
    @Test
    void normalLengthDoesNotChangeWhichWorldSideAFragmentOccupies() {
        var plane = new CutPlane(new Vec3(10, 64, -8), new Vec3(0, 4, 0));
        assertEquals(new Vec3(0, 1, 0), plane.normal());
        assertEquals(2.5, plane.signedDistance(new Vec3(-3, 66.5, 200)), 1.0E-10);
        assertEquals(-1.5, plane.signedDistance(new Vec3(10, 62.5, -8)), 1.0E-10);
        assertEquals(0, plane.signedDistance(plane.point()), 1.0E-10);
    }

    @Test
    void reversingTheAttackPlaneExchangesTheTwoHalves() {
        var point = new Vec3(3, 8, 11);
        var normal = new Vec3(2, -3, 4);
        var positive = new CutPlane(point, normal);
        var negative = new CutPlane(point, normal.scale(-1));
        var sample = new Vec3(9, 7, 14);
        assertEquals(-positive.signedDistance(sample), negative.signedDistance(sample), 1.0E-10);
    }

    @Test
    void rejectsDegenerateAndNonfiniteGeometry() {
        assertThrows(IllegalArgumentException.class, () -> new CutPlane(Vec3.ZERO, Vec3.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new CutPlane(Vec3.ZERO, new Vec3(0, Double.NaN, 1)));
        assertThrows(IllegalArgumentException.class,
                () -> new CutPlane(new Vec3(Double.POSITIVE_INFINITY, 0, 0), new Vec3(0, 1, 0)));
    }
}
