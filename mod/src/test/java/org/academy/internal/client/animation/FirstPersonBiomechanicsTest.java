package org.academy.internal.client.animation;

import net.minecraft.util.Mth;
import org.academy.api.common.ability.SkillCastPoseId;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FirstPersonBiomechanicsTest {
    @Test
    void emptyCastingHandStaysVisibleThroughEntryRecoilAndRecovery() {
        var normal = new Matrix4f().perspective(70 * Mth.DEG_TO_RAD, 16f / 9f, 0.05f, 100f);
        var narrow = new Matrix4f().perspective(60 * Mth.DEG_TO_RAD, 4f / 3f, 0.05f, 100f);
        var bob = new Matrix4f().translation(0.03f, -0.04f, 0.01f).rotateZ(0.06f).rotateY(-0.08f);
        for (var pose : SkillCastPoseId.values()) {
            if (pose == SkillCastPoseId.NONE) continue;
            for (float side : new float[]{-1, 1}) {
                for (int frame = 1; frame < 40; frame++) {
                    float progress = frame / 40f;
                    float weight = Math.min(1f, Math.min(progress / 0.16f, (1 - progress) / 0.28f));
                    weight = weight * weight * (3 - 2 * weight);
                    assertPalmVisible(pose, side, progress, weight, true, new Matrix4f(), normal);
                    assertPalmVisible(pose, side, progress, weight, true, bob, narrow);
                    if (pose.dualFirstPersonArm()) {
                        assertPalmVisible(pose, side, progress, weight, false, bob, narrow);
                    }
                }
            }
        }
    }

    private static void assertPalmVisible(SkillCastPoseId pose, float side, float progress, float weight,
                                          boolean primary, Matrix4f view, Matrix4f projection) {
        var solved = FirstPersonCastRenderer.solveFirstPersonArm(pose, primary, progress, progress / 2,
                progress, 0.45f, 0, 0, 1, side, weight, 0);
        var bend = JointBendField.arm(solved.elbowBendDeg() * Mth.DEG_TO_RAD,
                solved.forearmTwistDeg() * side * Mth.DEG_TO_RAD);
        FirstPersonCastRenderer.keepPalmInView(solved.armMatrix(), bend, view, projection);
        var palm = bend.deformPoint(0, 9, 0, 0, 0, new Vector3f()).mul(1f / 16);
        solved.armMatrix().transformPosition(palm);
        view.transformPosition(palm);
        projection.transformProject(palm);
        assertTrue(Math.abs(palm.x) < 1 && Math.abs(palm.y) < 1 && Math.abs(palm.z) < 1,
                () -> pose + " at " + progress + " lost the casting hand at " + palm);
    }

    @Test
    void all33FirstPersonPosesAnchorShoulderOutwardAndPreventRootInHandOutInversion() {
        float[] samples = {0.10f, 0.32f, 0.50f, 0.72f};
        for (SkillCastPoseId pose : SkillCastPoseId.values()) {
            if (pose == SkillCastPoseId.NONE) continue;
            for (float side : new float[]{1.0f, -1.0f}) {
                for (float u : samples) {
                    boolean[] hands = pose.dualFirstPersonArm() ? new boolean[]{true, false} : new boolean[]{true};
                    for (boolean primary : hands) {
                        var solved = FirstPersonCastRenderer.solveFirstPersonArm(
                                pose, primary, u, u * 1.1f, u, 0.45f,
                                0.0f, 0.0f, 1.0f, side, 1.0f, 0.0f);
                        var joints = FirstPersonCastRenderer.computeJointPositions(solved, side);

                        float shoulderOutward = side * joints.shoulder().x;
                        assertTrue(shoulderOutward >= 0.48f,
                                "Shoulder drifted inward for " + pose + " (primary=" + primary + ", u=" + u
                                        + "): shoulderOutward=" + shoulderOutward);

                        boolean wideSpreadPose = pose == SkillCastPoseId.ELECTRO_NOVA_BURST
                                || pose == SkillCastPoseId.VECTOR_WING_SURGE
                                || pose == SkillCastPoseId.WINGS_SPREAD;
                        if (!wideSpreadPose) {
                            float wristOutward = side * joints.wrist().x;
                            assertTrue(wristOutward < shoulderOutward,
                                    "Root-in/hand-out violation for " + pose + " (primary=" + primary
                                            + ", u=" + u + "): shoulder=" + shoulderOutward + ", wrist=" + wristOutward);
                        }

                        assertTrue(solved.elbowBendDeg() >= 0.0f && solved.elbowBendDeg() <= 125.0f);
                        assertTrue(solved.armMatrix().determinant() > 0.99f,
                                "Non-+1 determinant in " + pose + ": " + solved.armMatrix().determinant());
                    }
                }
            }
        }
    }

    @Test
    void perspectiveProjectedFirstPersonSlashMatchesWorldFanAcrossAllDirectionsAndBothHands() {
        assertFalse(SkillCastPoseId.SLASH_SWEEP.dualFirstPersonArm(),
                "Cut must NEVER raise offhand arm in first person");

        Vector3f[] headings = {
                new Vector3f(0.0f, 0.0f, 1.0f),
                new Vector3f(0.0f, -0.18f, -0.98f).normalize(),
                new Vector3f(1.0f, 0.12f, 0.0f).normalize(),
                new Vector3f(-1.0f, -0.10f, 0.0f).normalize()
        };
        float[] testAnglesDeg = {
                0.0f, -45.0f, 45.0f, -60.0f, 60.0f,
                -135.0f
        };

        for (Vector3f fwd : headings) {
            for (float side : new float[]{1.0f, -1.0f}) {
                for (float deg : testAnglesDeg) {
                    float rad = deg * Mth.DEG_TO_RAD;

                    var startArm = FirstPersonCastRenderer.solveFirstPersonArm(
                            SkillCastPoseId.SLASH_SWEEP, true, 0.14f, 0.06f, 0.0f, rad,
                            fwd.x, fwd.y, fwd.z, side, 1.0f, 0.0f);
                    var endArm = FirstPersonCastRenderer.solveFirstPersonArm(
                            SkillCastPoseId.SLASH_SWEEP, true, 0.68f, 0.28f, 0.0f, rad,
                            fwd.x, fwd.y, fwd.z, side, 1.0f, 0.0f);

                    Vector2f pStart = FirstPersonCastRenderer.computeJointPositions(startArm, side).projectedWrist();
                    Vector2f pEnd = FirstPersonCastRenderer.computeJointPositions(endArm, side).projectedWrist();
                    Vector2f projectedDelta = new Vector2f(pEnd).sub(pStart);
                    assertTrue(projectedDelta.length() > 0.20f, "Projected sweep too small");
                    projectedDelta.normalize();

                    Vector2f expectedWorldFan = CastPoseChoreography.resolveSlashSweep2D(
                            fwd.x, fwd.y, fwd.z, rad, new Vector2f());
                    float dot = projectedDelta.dot(expectedWorldFan);
                    assertTrue(dot > 0.94f,
                            "Projected 2D slash deviated from world fan at fwd=" + fwd + ", side=" + side
                                    + ", roll=" + deg + " deg: dot=" + dot
                                    + ", actual=" + projectedDelta + ", expected=" + expectedWorldFan);
                }
            }
        }
    }

    @Test
    void thirdPersonSlashStaysSingleHandedAndPreservesWorldPlaneForLeftHandedCasters() {
        var targetRight = new KinematicPlayerRig.PoseTarget();
        var targetLeft = new KinematicPlayerRig.PoseTarget();
        float rad = -45.0f * Mth.DEG_TO_RAD;

        for (float u : new float[]{0.12f, 0.30f, 0.55f, 0.85f}) {
            CastPoseChoreography.evaluate(
                    SkillCastPoseId.SLASH_SWEEP, u, u * 0.4f, 0.0f, rad,
                    0.0f, 0.0f, 1.0f, false, targetRight);
            assertEquals(0.0f, targetRight.leftArmWeight, 1.0e-6f);
            assertTrue(targetRight.rightArmWeight > 0.99f);

            CastPoseChoreography.evaluate(
                    SkillCastPoseId.SLASH_SWEEP, u, u * 0.4f, 0.0f, rad,
                    0.0f, 0.0f, 1.0f, true, targetLeft);
            assertEquals(0.0f, targetLeft.rightArmWeight, 1.0e-6f,
                    "Left-handed caster must swing ONLY the left arm (rightArmWeight=0)");
            assertTrue(targetLeft.leftArmWeight > 0.99f);

            assertEquals(targetRight.torsoYaw, targetLeft.torsoYaw, 1.0e-4f);
            assertEquals(targetRight.rightArmX, targetLeft.leftArmX, 1.0e-4f);
        }
    }
}
