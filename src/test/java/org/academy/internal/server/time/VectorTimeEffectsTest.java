package org.academy.internal.server.time;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.accelerator.VectorTimeEffects;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VectorTimeEffectsTest {
    @Test
    void localRateOnlyAcceptsTheThreeModesAndTheirOwnDurations() {
        for (double scale : new double[]{0, .5, 1.5}) {
            int maximum = scale == 0 ? 40 : 60;
            assertTrue(VectorTimeRuntime.validRate(scale, 1));
            assertTrue(VectorTimeRuntime.validRate(scale, maximum));
            assertFalse(VectorTimeRuntime.validRate(scale, 0));
            assertFalse(VectorTimeRuntime.validRate(scale, maximum + 1));
        }
        for (double scale : new double[]{-.5, .25, 1, Math.nextUp(1.5), Double.NaN, Double.POSITIVE_INFINITY}) {
            assertFalse(VectorTimeRuntime.validRate(scale, 10));
        }
        assertFalse(VectorTimeEffects.canApplyLocalRate(null, null, 0, 10));
    }

    @Test
    void stasisUsesAThreeDimensionalEyeRangeAndNeverClampsBadCentersOrTicks() {
        var eye = new Vec3(-15.25, 65.8, 1.125);
        assertTrue(VectorTimeRuntime.validCenter(eye, eye, 1));
        assertTrue(VectorTimeRuntime.validCenter(eye, eye.add(0, -16, 0), 30));
        assertFalse(VectorTimeRuntime.validCenter(eye, eye.add(0, 16, .1), 30));
        assertFalse(VectorTimeRuntime.validCenter(eye, eye.add(Double.NaN, 0, 0), 30));
        assertFalse(VectorTimeRuntime.validCenter(eye, eye.add(0, 0, Double.POSITIVE_INFINITY), 30));
        assertFalse(VectorTimeRuntime.validCenter(eye, null, 30));
        assertFalse(VectorTimeRuntime.validCenter(eye, eye, 0));
        assertFalse(VectorTimeRuntime.validCenter(eye, eye, 31));
        assertFalse(VectorTimeEffects.canStasis(null, eye, 30));
    }

    @Test
    void instantTranslationOnlyProtectsCommittedMovementAndBlocksReentrantControl() {
        var claims = new VectorTimeClaims();
        var id = UUID.randomUUID();
        assertFalse(claims.instant(id, 1, () -> {
            assertFalse(claims.available(id, true, 1));
            assertFalse(claims.instant(id, 1, () -> fail("Recursive control")));
            return false;
        }));
        assertThrows(IllegalStateException.class, () -> claims.instant(id, 2, () -> {
            throw new IllegalStateException("Teleport veto");
        }));
        assertTrue(claims.available(id, true, 2));
        assertTrue(claims.instant(id, 3, () -> true));
        assertFalse(claims.available(id, true, 62));
        var pause = claims.acquire(id, true, 63);
        assertFalse(claims.instant(id, 64, () -> fail("Control already active")));
        pause.release(65);
        assertFalse(claims.instant(id, 124, () -> fail("Recent hard control")));
        assertTrue(claims.instant(id, 125, () -> true));
    }

    @Test
    void onePositiveRateAndOneMaskingPauseAcrossAllCasters() {
        var claims = new VectorTimeClaims();
        var target = UUID.randomUUID();
        var rate = claims.acquire(target, false, 0);
        assertThrows(IllegalStateException.class, () -> claims.acquire(target, false, 1));
        var pause = claims.acquire(target, true, 2);
        assertThrows(IllegalStateException.class, () -> claims.acquire(target, true, 3));
        assertTrue(claims.available(UUID.randomUUID(), true, 3));
        pause.release(4);
        assertFalse(claims.available(target, false, 5));
        rate.release(6);
        assertTrue(claims.available(target, false, 6));
        assertFalse(claims.available(target, true, 63));
        assertTrue(claims.available(target, true, 64));
        var next = claims.acquire(target, true, 64);
        pause.release(65);
        assertFalse(claims.available(target, true, 125));
        next.release(126);
        claims.prune(185);
        assertFalse(claims.available(target, true, 185));
        claims.prune(186);
        assertTrue(claims.available(target, true, 186));
    }

    @Test
    void protectionSurvivesServerTickCounterWrap() {
        var claims = new VectorTimeClaims();
        var id = UUID.randomUUID();
        claims.acquire(id, true, Integer.MAX_VALUE - 10).release(Integer.MAX_VALUE);
        assertFalse(claims.available(id, true, Integer.MIN_VALUE + 58));
        assertTrue(claims.available(id, true, Integer.MIN_VALUE + 59));
    }

    @Test
    void opposingPlayerCapsNeverExtendAShorterWindow() {
        assertEquals(20, VectorTimeRuntime.duration(60, true, false));
        assertEquals(10, VectorTimeRuntime.duration(30, true, true));
        assertEquals(3, VectorTimeRuntime.duration(3, true, true));
        assertEquals(60, VectorTimeRuntime.duration(60, false, false));
        assertEquals(30, VectorTimeRuntime.duration(30, false, true));
    }

    @Test
    void redirectsAroundRecordedOriginPreservingVerticalMotionAndRelativeFacing() {
        var start = new Vec3(20, 30, 40);
        var frame = new TemporalMotion(17, start.add(8, 3, 0), new Vec3(2, -1, 3),
                30, 18, 12, 55, false, 2);
        var path = VectorMotionPath.of(start, -90);
        var turned = path.project(frame);
        assertEquals(0, turned.position().distanceTo(start.add(0, 3, -8)), 1e-9);
        assertEquals(0, turned.velocity().distanceTo(new Vec3(3, -1, -2)), 1e-9);
        assertEquals(-60, turned.yaw());
        assertEquals(-78, turned.body());
        assertEquals(-35, turned.head());
        assertEquals(frame.pitch(), turned.pitch());
        assertEquals(frame.fallDistance(), turned.fallDistance());
        assertEquals(frame.grounded(), turned.grounded());
        assertEquals(turned, path.project(frame));
        var restored = VectorMotionPath.of(start, 90).project(turned);
        assertEquals(0, frame.position().distanceTo(restored.position()), 1e-9);
        assertEquals(0, frame.velocity().distanceTo(restored.velocity()), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> VectorMotionPath.of(start, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> VectorMotionPath.of(start, Double.POSITIVE_INFINITY));
    }

    @Test
    void sweepsBothDirectionsWithoutTunnellingThroughThinWallsOrSnaggingTheFloor() {
        var body = new AABB(0, 0, 0, 1, 2, 1);
        var step = new Vec3(8, 0, 0);
        var wall = new AABB(4, 0, 0, 4.01, 3, 1);
        assertEquals(3.0 / 8, VectorMotionPath.fraction(body, step, wall), 1e-6);
        assertEquals((8 - 4.01) / 8, VectorMotionPath.fraction(body.move(step), step.scale(-1), wall), 1e-6);
        var floor = new AABB(-10, -1, -10, 10, 0, 10);
        assertEquals(1, VectorMotionPath.fraction(body, step, floor));
        assertEquals(1, VectorMotionPath.fraction(body, Vec3.ZERO, floor));
        assertEquals(0, VectorMotionPath.fraction(body, new Vec3(0, -1, 0), floor));
        assertEquals(1, VectorMotionPath.fraction(body, new Vec3(8, 0, 8), wall));
        assertEquals(1, VectorMotionPath.fraction(body, new Vec3(3, 0, 0), wall));
    }
}
