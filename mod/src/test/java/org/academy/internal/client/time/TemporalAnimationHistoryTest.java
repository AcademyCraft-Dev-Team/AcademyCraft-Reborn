package org.academy.internal.client.time;

import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.state.level.CameraEntityRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.component.SwingAnimation;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.client.time.TemporalAnimationHistory.CameraPose;
import org.academy.internal.client.time.TemporalAnimationHistory.Frame;
import org.academy.internal.client.time.TemporalAnimationHistory.History;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TemporalAnimationHistoryTest {
    @Test
    void cameraReplaysEyeHeightAndBobbingWithoutInventingAnExtraFlinch() {
        var history = new History();
        var camera = new CameraEntityRenderState();
        camera.hurtTime = 0;
        camera.backwardsInterpolatedWalkDistance = 4;
        camera.bob = 0.3F;
        var earlier = new Frame(5);
        earlier.camera = CameraPose.capture(camera, 1.6F);
        history.store(earlier);
        camera.hurtTime = 9.5F;
        camera.hurtDuration = 10;
        camera.hurtDir = 60;
        camera.preventFlinch = true;
        camera.backwardsInterpolatedWalkDistance = 6;
        camera.bob = 0.1F;
        var later = new Frame(6);
        later.camera = CameraPose.capture(camera, 1.2F);
        history.store(later);

        var laterSample = history.sample(5.75, 0);
        assertNotNull(laterSample);
        var sample = laterSample.camera();
        assertNotNull(sample);
        sample.apply(camera);
        assertEquals(1.3F, sample.eyeHeight(), 1.0E-6F);
        assertEquals(5.5F, camera.backwardsInterpolatedWalkDistance);
        assertEquals(0.15F, camera.bob, 1.0E-6F);
        assertEquals(9.5F, camera.hurtTime);
        assertEquals(10, camera.hurtDuration);
        assertEquals(60, camera.hurtDir);
        assertTrue(camera.preventFlinch);
        var earlierSample = history.sample(5.25, 0);
        assertNotNull(earlierSample);
        var earlierCamera = earlierSample.camera();
        assertNotNull(earlierCamera);
        earlierCamera.apply(camera);
        assertTrue(camera.hurtTime < 0);
        assertFalse(camera.preventFlinch);
    }

    @Test
    void samplesScaledWalkSwingAndDamageBackwardsWithoutAdvancingWhilePaused() {
        var history = new History();
        var pose = new HumanoidRenderState();
        pose.mainArm = HumanoidArm.RIGHT;
        pose.currentSwing = new LivingEntity.SwingDescription(
                InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, 6);
        pose.pose = Pose.CROUCHING;
        pose.isCrouching = true;
        pose.ageInTicks = 40;
        pose.walkAnimationPos = 8;
        pose.walkAnimationSpeed = 0.5F;
        pose.swingAnimation = 0.2F;
        pose.hasRedOverlay = true;
        var earlier = new Frame(5);
        earlier.captureRendered(pose, 0.9F);
        history.store(earlier);
        pose.pose = Pose.STANDING;
        pose.isCrouching = false;
        pose.ageInTicks = 42;
        pose.walkAnimationPos = 12;
        pose.walkAnimationSpeed = 1;
        pose.swingAnimation = 0.6F;
        pose.hasRedOverlay = false;

        earlier.captureRendered(pose, 0.1F);
        var later = new Frame(6);
        later.captureRendered(pose, 0.9F);
        history.store(later);

        var output = new HumanoidRenderState();
        var late = history.sample(5.75, 0);
        assertNotNull(late);
        late.apply(output);
        assertEquals(41.5F, output.ageInTicks);
        assertFalse(output.hasRedOverlay);
        var early = history.sample(5.25, 0);
        assertNotNull(early);
        early.apply(output);
        assertEquals(40.5F, output.ageInTicks);
        assertEquals(9, output.walkAnimationPos);
        assertEquals(0.625F, output.walkAnimationSpeed);
        assertEquals(0.3F, output.swingAnimation, 1.0E-6F);
        var swing = output.currentSwing;
        assertNotNull(swing);
        assertEquals(HumanoidArm.LEFT, swing.hand().asArm(output.mainArm));
        assertEquals(Pose.CROUCHING, output.pose);
        assertTrue(output.isCrouching);
        assertTrue(output.hasRedOverlay);
        var repeated = history.sample(5.25, 0);
        assertNotNull(repeated);
        repeated.apply(output);
        assertEquals(9, output.walkAnimationPos);
    }

    @Test
    void wrapsCompletedSwingsInsteadOfInventingAnExtraSwing() {
        var history = new History();
        var frame = new Frame(10);
        frame.attack = 0.8F;
        history.store(frame);
        history.store(new Frame(11));
        var end = history.sample(11, 0);
        assertNotNull(end);
        assertEquals(0, end.swing());
        var middle = history.sample(10.5, 0);
        assertNotNull(middle);
        assertEquals(0.9F, middle.swing(), 1.0E-6F);
    }

    @Test
    void ringKeepsBothEndpointsAndDropsOnlyDiscardedFutureOnResume() {
        var history = new History();
        for (int tick = 0; tick <= TemporalTimeline.MAX_TICKS + 1; tick++) history.store(new Frame(tick));
        assertNull(history.at(0));
        assertNotNull(history.at(1));
        assertNotNull(history.at(TemporalTimeline.MAX_TICKS + 1));
        assertTrue(history.branch(7));
        assertNotNull(history.at(7));
        assertNull(history.at(8));
        assertNull(history.at(TemporalTimeline.MAX_TICKS + 1));
        var replacement = new Frame(8);
        history.store(replacement);
        assertSame(replacement, history.at(8));
        assertFalse(history.branch(0));
    }

    @Test
    void bridgesBriefPacketGapsButNotMissingHistoryOrExpiredSamples() {
        var history = new History();
        var earlier = new Frame(3);
        earlier.age = 30;
        history.store(earlier);
        var later = new Frame(5);
        later.age = 34;
        history.store(later);
        var bridged = history.sample(4, 3);
        assertNotNull(bridged);
        assertEquals(32, bridged.age());
        assertNull(history.sample(3, 4));
        assertNull(history.sample(20, 3));
    }
}
