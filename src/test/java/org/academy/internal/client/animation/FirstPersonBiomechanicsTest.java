package org.academy.internal.client.animation;

import net.minecraft.util.Mth;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.internal.common.ability.darkmatter.skills.lv2.DarkmatterCut;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies all biomechanical, perspective-projected cut-plane, and single-hand invariants:
 * 1. First-person arms ALWAYS anchor the shoulder outward and prevent root-in/hand-out inversion.
 * 2. Perspective-projected 2D wrist trajectory (after dividing by depth -z!) matches the exact world
 *    VFX blade fan sweep across BOTH hands, ALL compass directions (+Z/-Z/+X/-X with pitch),
 *    and both forehand and Six-Wings PI-encoded backhand cuts.
 * 3. Third-person DarkmatterCut stays strictly single-handed for both right- and left-handed players
 *    without mirroring the world cut plane.
 */
class FirstPersonBiomechanicsTest {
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

                        // 1. Shoulder root MUST stay anchored outward near outer viewport edge!
                        float shoulderOutward = side * joints.shoulder().x;
                        assertTrue(shoulderOutward >= 0.48f,
                                "Shoulder drifted inward for " + pose + " (primary=" + primary + ", u=" + u
                                        + "): shoulderOutward=" + shoulderOutward);

                        // 2. For all forward-converging poses, wrist must never invert outward beyond shoulder!
                        boolean wideSpreadPose = pose == SkillCastPoseId.ELECTRO_NOVA_BURST
                                || pose == SkillCastPoseId.VECTOR_WING_SURGE
                                || pose == SkillCastPoseId.DARKMATTER_WINGS_SPREAD;
                        if (!wideSpreadPose) {
                            float wristOutward = side * joints.wrist().x;
                            assertTrue(wristOutward < shoulderOutward,
                                    "Root-in/hand-out violation for " + pose + " (primary=" + primary
                                            + ", u=" + u + "): shoulder=" + shoulderOutward + ", wrist=" + wristOutward);
                        }

                        // 3. Curved elbow bend within anatomical ROM [0, 125 deg] and valid positive matrix determinant!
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
        assertFalse(SkillCastPoseId.DARKMATTER_SLASH_SWEEP.dualFirstPersonArm(),
                "DarkmatterCut must NEVER raise offhand arm in first person");

        // Test all 4 cardinal directions INCLUDING pitched north (-Z) where rotationTo flips world +X to screen right!
        Vector3f[] headings = {
                new Vector3f(0.0f, 0.0f, 1.0f),              // South (+Z)
                new Vector3f(0.0f, -0.18f, -0.98f).normalize(), // North (-Z, pitched down)
                new Vector3f(1.0f, 0.12f, 0.0f).normalize(), // West (+X, pitched up)
                new Vector3f(-1.0f, -0.10f, 0.0f).normalize() // East (-X)
        };
        float[] testAnglesDeg = {
                0.0f, -45.0f, 45.0f, -60.0f, 60.0f,
                DarkmatterCut.Server.encodeSlashPoseRoll(45.0f * Mth.DEG_TO_RAD, -1) * Mth.RAD_TO_DEG
        };

        for (Vector3f fwd : headings) {
            for (float side : new float[]{1.0f, -1.0f}) {
                for (float deg : testAnglesDeg) {
                    float rad = deg * Mth.DEG_TO_RAD;
                    // Sample monotonic strike window (u = 0.14 start -> u = 0.68 end) at full active weight
                    var startArm = FirstPersonCastRenderer.solveFirstPersonArm(
                            SkillCastPoseId.DARKMATTER_SLASH_SWEEP, true, 0.14f, 0.06f, 0.0f, rad,
                            fwd.x, fwd.y, fwd.z, side, 1.0f, 0.0f);
                    var endArm = FirstPersonCastRenderer.solveFirstPersonArm(
                            SkillCastPoseId.DARKMATTER_SLASH_SWEEP, true, 0.68f, 0.28f, 0.0f, rad,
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
    void thirdPersonDarkmatterSlashStaysSingleHandedAndPreservesWorldPlaneForLeftHandedCasters() {
        var targetRight = new KinematicPlayerRig.PoseTarget();
        var targetLeft = new KinematicPlayerRig.PoseTarget();
        float rad = -45.0f * Mth.DEG_TO_RAD;

        for (float u : new float[]{0.12f, 0.30f, 0.55f, 0.85f}) {
            CastPoseChoreography.evaluate(
                    SkillCastPoseId.DARKMATTER_SLASH_SWEEP, u, u * 0.4f, 0.0f, rad,
                    0.0f, 0.0f, 1.0f, false, targetRight);
            assertEquals(0.0f, targetRight.leftArmWeight, 1.0e-6f);
            assertTrue(targetRight.rightArmWeight > 0.99f);

            CastPoseChoreography.evaluate(
                    SkillCastPoseId.DARKMATTER_SLASH_SWEEP, u, u * 0.4f, 0.0f, rad,
                    0.0f, 0.0f, 1.0f, true, targetLeft);
            assertEquals(0.0f, targetLeft.rightArmWeight, 1.0e-6f,
                    "Left-handed caster must swing ONLY the left arm (rightArmWeight=0)");
            assertTrue(targetLeft.leftArmWeight > 0.99f);
            // World cut vertical slope & torso yaw torque MUST NOT invert for left-handed caster!
            assertEquals(targetRight.torsoYaw, targetLeft.torsoYaw, 1.0e-4f);
            assertEquals(targetRight.rightArmX, targetLeft.leftArmX, 1.0e-4f);
        }
    }
}
