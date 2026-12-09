package org.academy.internal.client.animation;

import org.academy.internal.common.ability.darkmatter.skills.lv5.SixWingFlightState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SixWingMotionTest {
    @Test
    void switchingSpeedAndSamplingArmorAtTheSameTimePreservesPose() {
        var body = new WingFlightAnimationTimeline.Playback(WingFlightAnimationTimeline.Phase.IDLE, 0);
        var motion = new SixWingMotion(0);
        var open = motion.sample(13, true, SixWingFlightState.GROUND, false, body);
        assertEquals(1, open.opening());
        var changed = motion.sample(13, true, SixWingFlightState.FAST, false, body);
        assertArrayEquals(open.elevation(), changed.elevation());
        assertArrayEquals(open.sweep(), changed.sweep());
        var fast = motion.sample(45, true, SixWingFlightState.FAST, false, body);
        for (int joint : new int[]{0, 3, 6}) assertTrue(Math.abs(fast.sweep()[joint]) < 28);
        boolean sawFold = false, sawExtension = false;
        for (int t = 46; t <= 80; t++) {
            fast = motion.sample(t, true, SixWingFlightState.FAST, false, body);
            sawFold |= fast.twist()[2] > 10 && fast.sweep()[1] > 5;
            sawExtension |= fast.twist()[2] < .1;
        }
        assertTrue(sawFold && sawExtension);
        assertEquals(0, motion.sample(86, false, SixWingFlightState.FAST, false, body).opening());
    }

    @Test
    void standingClearanceOnlyRaisesTheLowerPair() {
        var body = new WingFlightAnimationTimeline.Playback(WingFlightAnimationTimeline.Phase.IDLE, 0);
        var ledge = new SixWingMotion(0).sample(24, true, SixWingFlightState.GROUND, false, body);
        var floor = new SixWingMotion(0).sample(24, true, SixWingFlightState.GROUND, true, body);
        for (int i = 0; i < 9; i++) {
            assertEquals(ledge.elevation()[i] + (i == 6 ? 34 : 0), floor.elevation()[i], .001f);
            assertEquals(ledge.sweep()[i], floor.sweep()[i]);
        }
    }
}
