package org.academy.internal.client.animation;

import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.internal.client.animation.SkillCastAnimationClient.FirstPersonSnapshot;
import org.academy.internal.client.animation.WingFlightAnimationTimeline.Phase;
import org.academy.internal.client.animation.WingFlightAnimationTimeline.Playback;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TemporalAvatarPoseTest {
    @Test
    void restoresExpiredCastAndWingClipWithoutRunningTheLiveControllers() {
        var first = pose(0.2F, 2);
        var last = pose(0.4F, 6);
        assertNull(last.interpolate(TemporalAvatarPose.IDLE, 1).cast());
        assertSame(last.cast(), last.interpolate(TemporalAvatarPose.IDLE, 0).cast());
        var sample = first.interpolate(last, 0.25F);
        assertEquals(Phase.STOP_FLYING_SLOW, sample.flight().phase());
        assertEquals(0.25F, sample.flight().clipTimeSeconds(), 1.0E-6F);
        var cast = sample.cast();
        assertNotNull(cast);
        assertEquals(0.25F, cast.elapsedSeconds(), 1.0E-6F);
        assertEquals(0.5F, sample.cast().normalizedProgress(), 1.0E-6F);
        assertEquals(0.25F, sample.cast().chargeProgress(), 1.0E-6F);
        var sampleWings = sample.wings();
        assertNotNull(sampleWings);
        assertEquals(3, sampleWings.sweep()[0]);
        var firstWings = first.wings();
        assertNotNull(firstWings);
        assertEquals(2, firstWings.sweep()[0]);
        assertSame(first, first.interpolate(last, 0));
    }

    @Test
    void aNewCastOfTheSameTypeDoesNotBlendAcrossItsRestart() {
        var old = pose(0.45F, 6);
        var next = pose(0.05F, 2);
        assertSame(old.cast(), old.interpolateCast(next, 0.25F));
        assertSame(next.cast(), old.interpolateCast(next, 0.75F));
    }

    private static TemporalAvatarPose pose(float elapsed, float sweep) {
        var flight = new Playback(Phase.STOP_FLYING_SLOW, elapsed);
        var wings = new SixWingMotion.Frame(1, new float[]{sweep}, new float[]{0}, new float[]{0});
        var cast = new FirstPersonSnapshot(SkillCastPoseId.MELT_PALM_BEAM, 1, elapsed * 2, elapsed, elapsed,
                false, 0, 0, 0, 1);
        return new TemporalAvatarPose(flight, wings, cast, false, true);
    }
}
