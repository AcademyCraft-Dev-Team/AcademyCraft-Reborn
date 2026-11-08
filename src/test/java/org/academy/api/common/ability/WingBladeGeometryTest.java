package org.academy.api.common.ability;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.vector.WingBladeGeometry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WingBladeGeometryTest {
    private static final Vec3 FORWARD = new Vec3(0, 0, 1);

    @Test
    void fourAdjacentSectorsCoverTheFull120DegreeFanOnce() {
        for (int blade = 0; blade < WingBladeGeometry.BLADE_COUNT; blade++) {
            for (int sample = 0; sample <= 64; sample++) {
                var point = WingBladeGeometry.slashPoint(Vec3.ZERO, FORWARD, blade, sample / 64.0, 32);
                assertEquals(32, point.length(), 1.0E-8);
                assertEquals(0, point.y, 1.0E-8);
                double yaw = Math.toDegrees(Math.atan2(-point.x, point.z));
                assertEquals(-60 + (blade + sample / 64.0) * 30, yaw, 1.0E-8);
            }
            if (blade > 0) assertEquals(0, WingBladeGeometry.slashPoint(Vec3.ZERO, FORWARD, blade, 0, 32)
                    .distanceTo(WingBladeGeometry.slashPoint(Vec3.ZERO, FORWARD, blade - 1, 1, 32)), 1.0E-8);
        }
    }

    @Test
    void fullRangeFanIncludesBothEdgesButExcludesOutsideAndRearTargets() {
        for (double yaw : new double[]{-60, 60}) assertTrue(hitsFan(targetAt(yaw, 31)));
        for (double yaw : new double[]{-75, 75, 180}) assertFalse(hitsFan(targetAt(yaw, 28)));
        assertFalse(hitsFan(targetAt(0, 36)));
        // A target inside one sector must not receive all four blades' damage.
        var target = targetAt(-45, 24);
        int hitSectors = 0;
        for (int blade = 0; blade < WingBladeGeometry.BLADE_COUNT; blade++) if (hitsBlade(target, blade)) hitSectors++;
        assertEquals(1, hitSectors);
    }

    private static AABB targetAt(double yaw, double range) {
        var center = new Vec3(-Math.sin(Math.toRadians(yaw)) * range, 0, Math.cos(Math.toRadians(yaw)) * range);
        return new AABB(center, center).inflate(.3);
    }

    private static boolean hitsFan(AABB target) {
        for (int blade = 0; blade < WingBladeGeometry.BLADE_COUNT; blade++) if (hitsBlade(target, blade)) return true;
        return false;
    }

    private static boolean hitsBlade(AABB target, int blade) {
        for (int sample = 0; sample <= 64; sample++) if (WingBladeGeometry.intersectsBlade(target, Vec3.ZERO,
                WingBladeGeometry.slashPoint(Vec3.ZERO, FORWARD, blade, sample / 64.0, WingBladeGeometry.SLASH_RANGE),
                WingBladeGeometry.BLADE_RADIUS)) return true;
        return false;
    }

    @Test
    void radialBladeIncludesNearTargetsInsteadOfOnlyItsDistantTip() {
        for (int blade = 0; blade < WingBladeGeometry.BLADE_COUNT; blade++) {
            var tip = WingBladeGeometry.slashPoint(Vec3.ZERO, FORWARD, blade, 65.0 / 110, 32);
            var center = tip.normalize().scale(3);
            var target = new AABB(center, center).inflate(0.3);
            assertTrue(WingBladeGeometry.intersectsBlade(target, Vec3.ZERO, tip, 1.25));
            assertTrue(tip.distanceTo(center) > 28);
        }
    }

    @Test
    void terrainClippedEndpointRejectsTargetsBehindTheObstacle() {
        var obstacle = FORWARD.scale(2);
        var behind = new AABB(-0.3, -0.3, 4.7, 0.3, 0.3, 5.3);
        assertFalse(WingBladeGeometry.intersectsBlade(behind, Vec3.ZERO, obstacle, 1.25));
        assertTrue(WingBladeGeometry.intersectsBlade(new AABB(-.3, -.3, 1, .3, .3, 1.6),
                Vec3.ZERO, obstacle, 1.25));
    }

    @Test
    void timeSubsamplesKeepNarrowRadialGapsAtMaximumRange() {
        for (int sample = 0; sample < 64; sample++) {
            var start = WingBladeGeometry.slashPoint(Vec3.ZERO, FORWARD, 0, sample / 64.0, 32);
            var end = WingBladeGeometry.slashPoint(Vec3.ZERO, FORWARD, 0, (sample + 1) / 64.0, 32);
            assertTrue(start.distanceTo(end) < WingBladeGeometry.BLADE_RADIUS);
        }
    }

    @Test
    void dashArrivesAtTheDeclaredDistanceWithACurvedMiddle() {
        assertEquals(Vec3.ZERO, WingBladeGeometry.dashPoint(Vec3.ZERO, FORWARD, 0, 24));
        assertEquals(0, WingBladeGeometry.dashPoint(Vec3.ZERO, FORWARD, 1, 24).distanceTo(FORWARD.scale(24)), 1.0E-8);
        assertTrue(Math.abs(WingBladeGeometry.dashPoint(Vec3.ZERO, FORWARD, .5, 24).x) > 2.9);
    }

    @Test
    void invalidDirectionsAndBoundsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> WingBladeGeometry.slashPoint(Vec3.ZERO, Vec3.ZERO, 0, .5, 32));
        assertThrows(IllegalArgumentException.class,
                () -> WingBladeGeometry.slashPoint(Vec3.ZERO, FORWARD, 4, .5, 32));
        assertThrows(IllegalArgumentException.class,
                () -> WingBladeGeometry.dashPoint(Vec3.ZERO, FORWARD, Double.NaN, 24));
    }
}
