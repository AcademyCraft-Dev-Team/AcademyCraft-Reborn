package org.academy.internal.client.animation;

import org.academy.api.common.ability.WingPose;
import org.academy.api.client.animation.WingFlightAnimationTimeline;
import org.junit.jupiter.api.Test;

import static org.academy.api.client.animation.WingFlightAnimationTimeline.Phase.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WingFlightAnimationTimelineTest {
    @Test
    void entersSlowFlightThroughTheAuthoredStartClip() {
        var timeline = new WingFlightAnimationTimeline();

        assertEquals(START_FLYING_SLOW, phase(timeline, WingPose.SLOW, 100.0f));
        assertEquals(START_FLYING_SLOW, phase(timeline, WingPose.SLOW, 109.9f));
        assertEquals(FLYING_SLOW, phase(timeline, WingPose.SLOW, 110.0f));
    }

    @Test
    void interruptedBoostReversesTheSameFrameEvenWhenInputChangesTwice() {
        var timeline = new WingFlightAnimationTimeline();
        timeline.update(WingPose.FAST, 0);
        var forward = timeline.update(WingPose.FAST, 18.5);
        assertEquals(START_FLYING_FAST, forward.phase());
        assertEquals(forward, timeline.update(WingPose.SLOW, 18.5));
        var returning = timeline.update(WingPose.SLOW, 21.5);
        assertEquals(0.275f, returning.clipTimeSeconds(), 0.0001f);
        assertEquals(returning, timeline.update(WingPose.FAST, 21.5));
        assertEquals(FLYING_FAST, phase(timeline, WingPose.FAST, 36));
    }

    @Test
    void brakingCanResumeOrContinueToIdleWithoutRestarting() {
        var timeline = new WingFlightAnimationTimeline();
        timeline.update(WingPose.FAST, 0);
        var brake = timeline.update(WingPose.SLOW, 34);
        assertEquals(QUIT_FLYING_FAST, brake.phase());
        var middle = timeline.update(WingPose.SLOW, 38);
        assertEquals(middle, timeline.update(WingPose.FAST, 38));
        assertEquals(0.1f, timeline.update(WingPose.FAST, 40).clipTimeSeconds(), 0.0001f);
        assertEquals(FLYING_FAST, phase(timeline, WingPose.FAST, 42));
        timeline.update(WingPose.SLOW, 45);
        assertEquals(QUIT_FLYING_FAST, phase(timeline, WingPose.IDLE, 49));
        assertEquals(STOP_FLYING_SLOW, phase(timeline, WingPose.IDLE, 55));
        assertEquals(IDLE, phase(timeline, WingPose.IDLE, 65));
    }

    @Test
    void acceleratesAndReturnsToSlowFlightThroughTransitionClips() {
        var timeline = new WingFlightAnimationTimeline();
        phase(timeline, WingPose.SLOW, 100.0f);
        phase(timeline, WingPose.SLOW, 110.0f);

        assertEquals(START_FLYING_FAST, phase(timeline, WingPose.FAST, 111.0f));
        assertEquals(FLYING_FAST, phase(timeline, WingPose.FAST, 131.0f));
        assertEquals(QUIT_FLYING_FAST, phase(timeline, WingPose.SLOW, 132.0f));
        assertEquals(FLYING_SLOW, phase(timeline, WingPose.SLOW, 142.0f));
    }

    @Test
    void directBoostStillEstablishesTheSlowPoseBeforeFastFlight() {
        var timeline = new WingFlightAnimationTimeline();

        assertEquals(START_FLYING_SLOW, phase(timeline, WingPose.FAST, 0.0f));
        assertEquals(START_FLYING_FAST, phase(timeline, WingPose.FAST, 10.0f));
        assertEquals(FLYING_FAST, phase(timeline, WingPose.FAST, 30.0f));
    }

    @Test
    void stoppingFastFlightPlaysTheBrakeClipBeforeIdle() {
        var timeline = new WingFlightAnimationTimeline();
        phase(timeline, WingPose.FAST, 0.0f);
        phase(timeline, WingPose.FAST, 30.0f);

        assertEquals(QUIT_FLYING_FAST, phase(timeline, WingPose.IDLE, 31.0f));
        assertEquals(STOP_FLYING_SLOW, phase(timeline, WingPose.IDLE, 41.0f));
        assertEquals(IDLE, phase(timeline, WingPose.IDLE, 51.0f));
    }

    @Test
    void stoppingSlowFlightReversesTheStartClipBeforeIdle() {
        var timeline = new WingFlightAnimationTimeline();
        phase(timeline, WingPose.SLOW, 100.0f);
        phase(timeline, WingPose.SLOW, 110.0f);

        var start = timeline.update(WingPose.IDLE, 111.0f);
        assertEquals(STOP_FLYING_SLOW, start.phase());
        assertEquals(0.5f, start.clipTimeSeconds(), 0.0001f);

        var middle = timeline.update(WingPose.IDLE, 116.0f);
        assertEquals(STOP_FLYING_SLOW, middle.phase());
        assertEquals(0.25f, middle.clipTimeSeconds(), 0.0001f);
        assertEquals(IDLE, phase(timeline, WingPose.IDLE, 121.0f));
    }

    @Test
    void releasingDuringTheStartClipReversesFromTheCurrentFrame() {
        var timeline = new WingFlightAnimationTimeline();
        timeline.update(WingPose.SLOW, 0.0f);
        timeline.update(WingPose.SLOW, 3.0f);

        var reversing = timeline.update(WingPose.IDLE, 3.0f);
        assertEquals(STOP_FLYING_SLOW, reversing.phase());
        assertEquals(0.15f, reversing.clipTimeSeconds(), 0.0001f);
        assertEquals(IDLE, phase(timeline, WingPose.IDLE, 6.0f));
    }

    private static WingFlightAnimationTimeline.Phase phase(
            WingFlightAnimationTimeline timeline,
            WingPose pose,
            float tick
    ) {
        return timeline.update(pose, tick).phase();
    }
}
