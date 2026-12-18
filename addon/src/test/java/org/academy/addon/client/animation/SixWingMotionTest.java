package org.academy.addon.client.animation;

import org.academy.addon.common.darkmatter.skills.lv5.SixWingFlightState;
import org.academy.internal.client.animation.WingFlightAnimationTimeline;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SixWingMotionTest {
    private static final WingFlightAnimationTimeline.Playback IDLE =
            new WingFlightAnimationTimeline.Playback(WingFlightAnimationTimeline.Phase.IDLE, 0);

    @Test
    void deployStrikeAndFoldUseEntityTime() {
        var motion = new SixWingMotion(0);
        var open = motion.sample(13, true, SixWingFlightState.GROUND, true, IDLE);
        assertEquals(1, open.opening());
        motion.strike(13);
        var strike = motion.sample(16, true, SixWingFlightState.GROUND, true, IDLE);
        assertTrue(strike.elevation()[0] < open.elevation()[0] - 5);
        assertArrayEquals(strike.sweep(), motion.sample(16, true, SixWingFlightState.GROUND, true, IDLE).sweep());
        assertEquals(0, motion.sample(22, false, SixWingFlightState.GROUND, false, IDLE).opening());
    }

    @Test
    void everyFlightModeProducesNineFiniteJointRotations() {
        var motion = new SixWingMotion(0);
        int tick = 0;
        for (var mode : SixWingFlightState.values()) {
            for (int i = 0; i < 48; i++) {
                var frame = motion.sample(++tick, true, mode, false, IDLE);
                for (var axis : new float[][]{frame.sweep(), frame.elevation(), frame.twist()}) {
                    assertEquals(9, axis.length);
                    for (var value : axis) assertTrue(Float.isFinite(value));
                }
            }
        }
    }
}
