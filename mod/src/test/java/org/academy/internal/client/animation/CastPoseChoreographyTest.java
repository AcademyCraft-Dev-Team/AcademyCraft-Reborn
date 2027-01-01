package org.academy.internal.client.animation;

import org.academy.api.common.ability.SkillCastPoseId;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CastPoseChoreographyTest {
    @Test
    void everyAuthoredPoseMaintainsZeroLimbSeparationAcrossFullCurvedTimeline() {
        var head = new KinematicPlayerRig.SolvedPart(0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f);
        var body = new KinematicPlayerRig.SolvedPart(0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f);
        var steveR = new KinematicPlayerRig.SolvedPart(-5.0f, 2.0f, 0.0f, 0.0f, 0.0f, 0.0f);
        var steveL = new KinematicPlayerRig.SolvedPart(5.0f, 2.0f, 0.0f, 0.0f, 0.0f, 0.0f);
        var slimR = new KinematicPlayerRig.SolvedPart(-5.0f, 2.5f, 0.0f, 0.0f, 0.0f, 0.0f);
        var slimL = new KinematicPlayerRig.SolvedPart(5.0f, 2.5f, 0.0f, 0.0f, 0.0f, 0.0f);
        var legR = new KinematicPlayerRig.SolvedPart(-1.9f, 12.0f, 0.0f, 0.0f, 0.0f, 0.0f);
        var legL = new KinematicPlayerRig.SolvedPart(1.9f, 12.0f, 0.0f, 0.0f, 0.0f, 0.0f);

        float[] samples = {0.05f, 0.22f, 0.45f, 0.72f, 0.95f};
        var target = new KinematicPlayerRig.PoseTarget();

        for (var pose : SkillCastPoseId.values()) {
            if (pose == SkillCastPoseId.NONE) continue;
            for (float u : samples) {
                for (boolean slim : new boolean[]{false, true}) {
                    var rArm = slim ? slimR : steveR;
                    var lArm = slim ? slimL : steveL;
                    CastPoseChoreography.evaluate(pose, u, u * 1.2f, u, 0.55f, target);
                    if (!pose.fullBody()) {
                        target.legWeight = 0.0f;
                        target.pelvisX = target.pelvisY = target.pelvisZ = 0.0f;
                    }
                    var solved = KinematicPlayerRig.solve(
                            head, body, rArm, lArm, legR, legL,
                            target, 1.0f, 0.0f, false, false, false
                    );

                    var qBody = new Quaternionf().rotationZYX(solved.body().zRot(), solved.body().yRot(), solved.body().xRot());
                    var bodyWaist = qBody.transform(
                                    solved.bodyBend().deformPoint(0.0f, KinematicPlayerRig.WAIST_Y, 0.0f, 0.0f, 0.0f, new Vector3f()))
                            .add(solved.body().x(), solved.body().y(), solved.body().z());
                    var hipMid = new Vector3f(
                            (solved.rightLeg().x() + solved.leftLeg().x()) * 0.5f,
                            (solved.rightLeg().y() + solved.leftLeg().y()) * 0.5f,
                            (solved.rightLeg().z() + solved.leftLeg().z()) * 0.5f
                    );
                    assertEquals(0.0f, bodyWaist.distance(hipMid), 1.0e-3f,
                            "Waist separated for " + pose + " at u=" + u);

                    var expectedNeck = qBody.transform(
                                    solved.bodyBend().deformPoint(0.0f, 0.0f, 0.0f, 0.0f, 0.0f, new Vector3f()))
                            .add(solved.body().x(), solved.body().y(), solved.body().z());
                    assertEquals(0.0f,
                            expectedNeck.distance(solved.head().x(), solved.head().y(), solved.head().z()),
                            1.0e-3f, "Neck separated for " + pose + " at u=" + u);

                    var expectedR = qBody.transform(
                                    solved.bodyBend().deformPoint(rArm.x(), rArm.y(), rArm.z(), 0.0f, 0.0f, new Vector3f()))
                            .add(solved.body().x(), solved.body().y(), solved.body().z());
                    assertTrue(expectedR.distance(solved.rightArm().x(), solved.rightArm().y(), solved.rightArm().z()) <= 0.40f,
                            "Right shoulder separated for " + pose + " at u=" + u);

                    var expectedL = qBody.transform(
                                    solved.bodyBend().deformPoint(lArm.x(), lArm.y(), lArm.z(), 0.0f, 0.0f, new Vector3f()))
                            .add(solved.body().x(), solved.body().y(), solved.body().z());
                    assertTrue(expectedL.distance(solved.leftArm().x(), solved.leftArm().y(), solved.leftArm().z()) <= 0.40f,
                            "Left shoulder separated for " + pose + " at u=" + u);

                    assertTrue(Float.isFinite(solved.rightArm().xRot()) && Float.isFinite(solved.leftArm().xRot()),
                            "Non-finite angle for " + pose);
                }
            }
        }
    }

    @Test
    void allOneShotChoreographiesAreContinuousAcrossAnticipationAndJointBends() {
        var prev = new KinematicPlayerRig.PoseTarget();
        var curr = new KinematicPlayerRig.PoseTarget();
        float maxStepRad = 0.18f;
        for (var pose : SkillCastPoseId.values()) {
            if (pose == SkillCastPoseId.NONE || pose.defaultLooping()) continue;
            CastPoseChoreography.evaluate(pose, 0.0f, 0.0f, 0.0f, 0.3f, prev);
            for (int step = 1; step <= 500; step++) {
                float u = step / 500.0f;
                CastPoseChoreography.evaluate(pose, u, u * 0.5f, 0.0f, 0.3f, curr);
                assertTrue(Math.abs(curr.rightArmX - prev.rightArmX) <= maxStepRad,
                        "RightArmX snap in " + pose + " at u=" + u);
                assertTrue(Math.abs(curr.leftArmX - prev.leftArmX) <= maxStepRad,
                        "LeftArmX snap in " + pose + " at u=" + u);
                assertTrue(Math.abs(curr.rightArmZ - prev.rightArmZ) <= maxStepRad,
                        "RightArmZ snap in " + pose + " at u=" + u);
                assertTrue(Math.abs(curr.leftArmZ - prev.leftArmZ) <= maxStepRad,
                        "LeftArmZ snap in " + pose + " at u=" + u);
                assertTrue(Math.abs(curr.rightElbowBend - prev.rightElbowBend) <= maxStepRad,
                        "RightElbowBend snap in " + pose + " at u=" + u);
                assertTrue(Math.abs(curr.leftElbowBend - prev.leftElbowBend) <= maxStepRad,
                        "LeftElbowBend snap in " + pose + " at u=" + u);
                assertTrue(Math.abs(curr.rightKneeBend - prev.rightKneeBend) <= maxStepRad,
                        "RightKneeBend snap in " + pose + " at u=" + u);
                assertTrue(Math.abs(curr.leftKneeBend - prev.leftKneeBend) <= maxStepRad,
                        "LeftKneeBend snap in " + pose + " at u=" + u);
                var tmp = prev;
                prev = curr;
                curr = tmp;
            }
        }
    }
}
