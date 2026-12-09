package org.academy.internal.common.ability.darkmatter.skills.lv5;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.academy.internal.common.ability.darkmatter.skills.lv5.SixWingFlightState.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SixWingFlightStateTest {
    @Test
    void sprintRequiresSustainedHorizontalFlightAndHasAReleaseGracePeriod() {
        var tracker = new SixWingFlightState.Tracker();
        assertEquals(GROUND, tracker.sample(false, Vec3.ZERO, .05f));
        for (int tick = 1; tick <= 3; tick++)
            assertEquals(SLOW, tracker.sample(true, new Vec3(tick, 0, 0), .05f));
        var last = new Vec3(4, 0, 0);
        assertEquals(FAST, tracker.sample(true, last, .05f));
        for (int tick = 1; tick < 5; tick++)
            assertEquals(FAST, tracker.sample(true, last, .05f));
        assertEquals(HOVER, tracker.sample(true, last, .05f));
        assertEquals(SLOW, tracker.sample(true, last.add(1, 0, 0), .05f));
        assertEquals(SLOW, tracker.sample(true, last.add(1, .5, 0), .05f));
        assertEquals(GROUND, tracker.sample(false, last, .05f));
    }

    @Test
    void missingOneMovementSampleDoesNotReplayTakeoff() {
        var tracker = new SixWingFlightState.Tracker();
        var here = new Vec3(.4, 0, 0);
        tracker.sample(false, Vec3.ZERO, .05f);
        assertEquals(SLOW, tracker.sample(true, here, .05f));
        for (int i = 0; i < 4; i++) assertEquals(SLOW, tracker.sample(true, here, .05f));
        assertEquals(HOVER, tracker.sample(true, here, .05f));
    }
}
