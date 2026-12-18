package org.academy.internal.server.time;

import net.minecraft.world.phys.Vec3;
import org.academy.api.server.time.TemporalTimeline;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TemporalHistoryTest {
    @Test
    void retainsBothEndpointsAndClampsSeeksToTheRing() {
        var history = new TemporalHistory<>(3, 0);
        assertEquals(0, history.rewind(3, 1));
        for (int i = 1; i < 100; i++) history.append(i);
        assertEquals(96, history.firstTick());
        assertEquals(3, history.rewind(Integer.MAX_VALUE, 2));
        assertFalse(history.advance());
        assertEquals(97, history.current());
        assertTrue(history.advance());
        assertEquals(96, history.current());
        assertEquals(0, history.available());
        assertThrows(IllegalArgumentException.class, () -> history.frame(95));
        assertThrows(IllegalArgumentException.class, () -> history.frame(100));
    }

    @Test
    void resumingAtFractionalTimeReplacesTheEndpointAndDiscardsTheFuture() {
        var history = new TemporalHistory<>(3, "a");
        history.append("b");
        history.append("c");
        history.append("d");
        history.rewind(3, 1.25);
        assertFalse(history.advance());
        assertEquals(1.75, history.time());
        assertEquals("c", history.current());
        assertThrows(IllegalStateException.class, () -> history.append("future"));
        history.branch("blend");
        assertEquals(1, history.available());
        assertThrows(IllegalArgumentException.class, () -> history.frame(2));
        history.append("new");
        assertEquals(2, history.rewind(10, 1));
        assertFalse(history.advance());
        assertEquals("blend", history.current());
        assertTrue(history.advance());
        assertEquals("a", history.current());
    }

    @Test
    void fractionalRatesFinishAtAnExactTickAndCanBeRetargeted() {
        var history = new TemporalHistory<>(4, 0);
        for (int i = 1; i <= 4; i++) history.append(i);
        history.rewind(3, 0.3);
        for (int i = 0; i < 9; i++) assertFalse(history.advance());
        assertTrue(history.advance());
        assertEquals(1, history.time());
        history.rewind(1, 0.25);
        assertFalse(history.advance());
        assertEquals(1, history.rewind(50, 4));
        assertTrue(history.advance());
        assertEquals(0, history.time());
    }

    @Test
    void rejectsUnsafeHistoryAndSpeedWithoutMutatingTheCursor() {
        assertThrows(IllegalArgumentException.class, () -> new TemporalHistory<>(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new TemporalHistory<>(TemporalTimeline.MAX_TICKS + 1, 0));
        var history = new TemporalHistory<>(1, 0);
        history.append(1);
        assertThrows(IllegalArgumentException.class, () -> history.rewind(0, 1));
        for (double rate : new double[]{-1, 0, 0.1, 4.01, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> history.rewind(1, rate));
        }
        assertEquals(1, history.time());
    }

    @Test
    void motionInterpolatesAcrossTheYawWrapWithoutSpinning() {
        var after = new TemporalMotion(42, new Vec3(8, 4, 2), Vec3.ZERO, 175, -20, -175, 178, true, 0);
        var before = new TemporalMotion(42, Vec3.ZERO, new Vec3(2, 4, 6), -175, 20, 175, -178, false, 6);
        var middle = after.towards(before, 0.5);
        assertEquals(new Vec3(4, 2, 1), middle.position());
        assertEquals(new Vec3(1, 2, 3), middle.velocity());
        assertEquals(180, Math.abs(middle.yaw()));
        assertEquals(180, Math.abs(middle.body()));
        assertEquals(180, Math.abs(middle.head()));
        assertEquals(0, middle.pitch());
        assertFalse(middle.grounded());
        assertEquals(3, middle.fallDistance());
    }
}
