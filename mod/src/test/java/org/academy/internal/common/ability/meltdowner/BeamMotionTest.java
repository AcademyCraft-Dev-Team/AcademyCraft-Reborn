package org.academy.internal.common.ability.meltdowner;

import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.meltdowner.Meltdowner.Client.BeamMotion;
import org.academy.internal.common.ability.meltdowner.Meltdowner.Client.BeamPose;
import org.academy.internal.common.network.SkillVfxState;
import org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BeamMotionTest {
    private static final Vec3 EYE = new Vec3(12_345_678.5, 86.75, -15_432_100.5);
    private static final UUID OWNER = new UUID(1, 2);

    private static Vec3 travel(int fps, BeamMotion.Mode mode) {
        var motion = new BeamMotion();
        var result = Vec3.ZERO;
        for (int i = 0; i <= fps; i++) {
            float time = i / (float) fps;
            result = motion.follow(EYE.add(4 * time, 2 * time, -3 * time), time, mode);
        }
        return result;
    }

    private static Vec3 orbit(HighSpeedElectronBeam.OrbitAttachment attachment, float pitch, float yaw) {
        var view = BeamPose.at(EYE, pitch, yaw);
        return attachment.origin(view.origin(), view.direction(), view.right());
    }

    @Test
    void handFollowsImmediatelyAndSettlesWithoutOscillation() {
        var motion = new BeamMotion();
        var target = EYE.add(0.3, 0.1, 0);
        assertEquals(EYE, motion.follow(EYE, 0, BeamMotion.Mode.HAND));
        var start = motion.follow(target, 1f / 60, BeamMotion.Mode.HAND);
        double lag = start.distanceTo(target);
        assertTrue(lag > 0.01 && lag <= 0.055);
        for (int i = 2; i <= 16; i++) {
            var point = motion.follow(target, i / 60f, BeamMotion.Mode.HAND);
            assertTrue(point.x <= target.x && point.y <= target.y);
            assertTrue(point.distanceTo(target) <= lag);
            lag = point.distanceTo(target);
        }
        assertTrue(lag < 0.0001);
    }

    @Test
    void linearTravelIsFrameRateIndependentAndOrbsHaveMoreInertia() {
        for (var mode : BeamMotion.Mode.values()) {
            var reference = travel(60, mode);
            for (var fps : new int[]{20, 30, 90, 144, 240}) {
                assertTrue(reference.distanceTo(travel(fps, mode)) < 1e-6);
            }
        }
        assertTrue(travel(60, BeamMotion.Mode.HAND).x > travel(60, BeamMotion.Mode.ORBIT).x);
    }

    @Test
    void fastTurnsStayBoundedAndDiscontinuitiesResetVelocity() {
        var motion = new BeamMotion();
        var target = EYE.add(3.9, 0, 0);
        motion.follow(EYE, 0, BeamMotion.Mode.ORBIT);
        var turned = motion.follow(target, 0.01f, BeamMotion.Mode.ORBIT);
        assertTrue(turned.distanceTo(target) <= 0.18);
        assertEquals(turned, motion.follow(EYE, 0.01f, BeamMotion.Mode.ORBIT));
        var teleported = target.add(0, 0, 12);
        assertEquals(teleported, motion.follow(teleported, 0.02f, BeamMotion.Mode.ORBIT));
        assertEquals(teleported, motion.follow(teleported, 0.03f, BeamMotion.Mode.ORBIT));
        assertEquals(target, motion.follow(target, 0, BeamMotion.Mode.ORBIT));
        assertEquals(EYE, motion.follow(EYE, 1, BeamMotion.Mode.ORBIT));
    }

    @Test
    void releaseSettlesAtTheServerOriginWithoutContinuingToFollow() {
        var motion = new BeamMotion();
        var origin = EYE.add(0.2, 0, 0);
        assertEquals(origin, motion.release(origin, 0));
        motion.follow(EYE, 1, BeamMotion.Mode.ORBIT);
        assertEquals(EYE, motion.release(origin, 1));
        assertEquals(0.1, motion.release(origin, 1.045f).distanceTo(origin), 1e-6);
        assertEquals(origin, motion.release(origin, 1.1f));
        assertEquals(Vec3.ZERO, motion.release(Vec3.ZERO, 1.01f));
    }

    @Test
    void miningKeepsItsAimWhileCannonConvergesFromEitherHand() {
        var view = BeamPose.at(EYE, 63, -128);
        var mining = view.mounted(new SkillVfxState.BeamAnchor(OWNER, 0, 0, 0, 0));
        assertEquals(EYE, mining.origin());
        assertEquals(view.end(48), mining.end(48));
        for (var side : new float[]{-0.35f, 0.35f}) {
            assertEquals(0.35, mining.muzzle(side).distanceTo(EYE), 1e-6);
            var cannon = view.mounted(new SkillVfxState.BeamAnchor(OWNER, 0.2f, 0.3f, side, 85));
            var center = EYE.add(0, -0.3, 0).add(view.direction().scale(0.2));
            var target = center.add(view.direction().scale(85));
            assertEquals(side, cannon.muzzle(0).subtract(center).dot(view.right()), 1e-6);
            assertTrue(cannon.end((float) cannon.origin().distanceTo(target)).distanceTo(target) < 1e-5);
            assertTrue(cannon.end(4).distanceTo(cannon.origin()) < 4.00001);
            assertTrue(cannon.end(4).subtract(center).dot(view.right()) * side > 0.1);
        }
    }

    @Test
    void orbitKeepsItsOrientationAtBothPolesAndAcrossYawWrap() {
        for (int index = 0; index < 8; index++) {
            var attachment = new HighSpeedElectronBeam.OrbitAttachment(2, index, 8);
            for (float pitch : new float[]{-90, 90}) {
                var vertical = orbit(attachment, pitch, 30);
                assertTrue(vertical.distanceTo(orbit(attachment, pitch * 0.9999f, 30)) < 0.001);
                assertTrue(orbit(attachment, pitch, 179.99f).distanceTo(orbit(attachment, pitch, -179.99f)) < 0.001);
            }
        }
    }
}
