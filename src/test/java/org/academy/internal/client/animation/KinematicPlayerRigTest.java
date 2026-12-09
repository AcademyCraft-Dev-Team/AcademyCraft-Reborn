package org.academy.internal.client.animation;

import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KinematicPlayerRigTest {
    private static KinematicPlayerRig.SolvedPart steveHead() {
        return new KinematicPlayerRig.SolvedPart(0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f);
    }

    private static KinematicPlayerRig.SolvedPart steveBody() {
        return new KinematicPlayerRig.SolvedPart(0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f);
    }

    private static KinematicPlayerRig.SolvedPart steveRightArm() {
        return new KinematicPlayerRig.SolvedPart(-5.0f, 2.0f, 0.0f, 0.0f, 0.0f, 0.0f);
    }

    private static KinematicPlayerRig.SolvedPart steveLeftArm() {
        return new KinematicPlayerRig.SolvedPart(5.0f, 2.0f, 0.0f, 0.0f, 0.0f, 0.0f);
    }

    private static KinematicPlayerRig.SolvedPart steveRightLeg() {
        return new KinematicPlayerRig.SolvedPart(-1.9f, 12.0f, 0.0f, 0.0f, 0.0f, 0.0f);
    }

    private static KinematicPlayerRig.SolvedPart steveLeftLeg() {
        return new KinematicPlayerRig.SolvedPart(1.9f, 12.0f, 0.0f, 0.0f, 0.0f, 0.0f);
    }

    @Test
    void curvedWaistLocksPelvisBottomAndCarriesHeadAndShouldersSeamlessly() {
        var target = new KinematicPlayerRig.PoseTarget();
        target.torsoPitch = 30.0f * Mth.DEG_TO_RAD;
        target.torsoYaw = -35.0f * Mth.DEG_TO_RAD;
        target.torsoRoll = 16.0f * Mth.DEG_TO_RAD;
        target.pelvisY = 2.0f;
        target.rightArmX = -110.0f * Mth.DEG_TO_RAD;
        target.rightElbowBend = 65.0f * Mth.DEG_TO_RAD;
        target.rightArmWeight = 1.0f;
        target.leftArmX = 25.0f * Mth.DEG_TO_RAD;
        target.leftElbowBend = 40.0f * Mth.DEG_TO_RAD;
        target.leftArmWeight = 1.0f;
        target.rightLegX = -32.0f * Mth.DEG_TO_RAD;
        target.rightKneeBend = 55.0f * Mth.DEG_TO_RAD;
        target.leftLegX = 24.0f * Mth.DEG_TO_RAD;
        target.leftKneeBend = 30.0f * Mth.DEG_TO_RAD;
        target.legWeight = 1.0f;

        var solved = KinematicPlayerRig.solve(
                steveHead(), steveBody(), steveRightArm(), steveLeftArm(), steveRightLeg(), steveLeftLeg(),
                target, 1.0f, 0.0f, false, false, false
        );

        assertTrue(solved.bodyBend().isActive());
        assertTrue(solved.rightArmBend().isActive());
        assertTrue(solved.rightLegBend().isActive());

        // Reconstruct world position of the deformed torso's bottom-center waist (local y = 12 in curved spine).
        var qBaseBody = new Quaternionf().rotationZYX(solved.body().zRot(), solved.body().yRot(), solved.body().xRot());
        var localWaist = solved.bodyBend().deformPoint(0.0f, KinematicPlayerRig.WAIST_Y, 0.0f, 0.0f, 0.0f, new Vector3f());
        var bodyWaist = qBaseBody.transform(localWaist).add(solved.body().x(), solved.body().y(), solved.body().z());

        var hipCenter = new Vector3f(
                (solved.rightLeg().x() + solved.leftLeg().x()) * 0.5f,
                (solved.rightLeg().y() + solved.leftLeg().y()) * 0.5f,
                (solved.rightLeg().z() + solved.leftLeg().z()) * 0.5f
        );

        // Zero separation invariant: lower abdomen coincides with hip center to sub-thousandth of a pixel.
        assertEquals(0.0f, bodyWaist.distance(hipCenter), 1.0e-3f);

        // Zero separation invariant: head sits exactly on the deformed curved spine's neck socket (local 0, 0, 0).
        var expectedNeckLocal = solved.bodyBend().deformPoint(0.0f, 0.0f, 0.0f, 0.0f, 0.0f, new Vector3f());
        var expectedNeck = qBaseBody.transform(expectedNeckLocal).add(solved.body().x(), solved.body().y(), solved.body().z());
        assertEquals(0.0f, expectedNeck.distance(solved.head().x(), solved.head().y(), solved.head().z()), 1.0e-3f);

        // Zero separation invariant: both shoulders ride the curved upper chest wall (<= 0.35 px tuck).
        var expectedRSh = qBaseBody.transform(
                solved.bodyBend().deformPoint(-5.0f, 2.0f, 0.0f, 0.0f, 0.0f, new Vector3f()))
                .add(solved.body().x(), solved.body().y(), solved.body().z());
        assertTrue(expectedRSh.distance(solved.rightArm().x(), solved.rightArm().y(), solved.rightArm().z()) <= 0.40f);

        var expectedLSh = qBaseBody.transform(
                solved.bodyBend().deformPoint(5.0f, 2.0f, 0.0f, 0.0f, 0.0f, new Vector3f()))
                .add(solved.body().x(), solved.body().y(), solved.body().z());
        assertTrue(expectedLSh.distance(solved.leftArm().x(), solved.leftArm().y(), solved.leftArm().z()) <= 0.40f);
    }

    @Test
    void preservesAlexSlimArmRestPivotAndBentKneeGroundPinning() {
        var slimRight = new KinematicPlayerRig.SolvedPart(-5.0f, 2.5f, 0.0f, 0.0f, 0.0f, 0.0f);
        var slimLeft = new KinematicPlayerRig.SolvedPart(5.0f, 2.5f, 0.0f, 0.0f, 0.0f, 0.0f);
        var target = new KinematicPlayerRig.PoseTarget();
        target.torsoYaw = 25.0f * Mth.DEG_TO_RAD;
        target.rightLegX = -32.0f * Mth.DEG_TO_RAD;
        target.rightKneeBend = 48.0f * Mth.DEG_TO_RAD;
        target.leftLegX = 28.0f * Mth.DEG_TO_RAD;
        target.leftKneeBend = 24.0f * Mth.DEG_TO_RAD;
        target.legWeight = 1.0f;

        var solved = KinematicPlayerRig.solve(
                steveHead(), steveBody(), slimRight, slimLeft, steveRightLeg(), steveLeftLeg(),
                target, 1.0f, 0.0f, false, false, false
        );

        // Measure ACTUAL rendered deformed sole point transformed by full hip quaternion -> must land on Y=24!
        var qRLeg = new Quaternionf().rotationZYX(solved.rightLeg().zRot(), solved.rightLeg().yRot(), solved.rightLeg().xRot());
        var rSole = qRLeg.transform(solved.rightLegBend().deformPoint(0.0f, 12.0f, 0.0f, 0.0f, 0.0f, new Vector3f()));
        var qLLeg = new Quaternionf().rotationZYX(solved.leftLeg().zRot(), solved.leftLeg().yRot(), solved.leftLeg().xRot());
        var lSole = qLLeg.transform(solved.leftLegBend().deformPoint(0.0f, 12.0f, 0.0f, 0.0f, 0.0f, new Vector3f()));
        float rFootY = solved.rightLeg().y() + rSole.y;
        float lFootY = solved.leftLeg().y() + lSole.y;
        assertEquals(24.0f, Math.max(rFootY, lFootY), 0.05f);

        // Slim arm rest Y=2.5 is rigidly carried on the curved upper chest.
        var qBaseBody = new Quaternionf().rotationZYX(solved.body().zRot(), solved.body().yRot(), solved.body().xRot());
        var expectedSlimRight = qBaseBody.transform(
                solved.bodyBend().deformPoint(-5.0f, 2.5f, 0.0f, 0.0f, 0.0f, new Vector3f()))
                .add(solved.body().x(), solved.body().y(), solved.body().z());
        assertEquals(expectedSlimRight.y, solved.rightArm().y(), 1.0e-3f);
    }

    @Test
    void sprintingAttenuatesLowerBodyOverrideWhileKeepingUpperBodyAttached() {
        var target = new KinematicPlayerRig.PoseTarget();
        target.torsoPitch = 20.0f * Mth.DEG_TO_RAD;
        target.rightLegX = -50.0f * Mth.DEG_TO_RAD;
        target.rightKneeBend = 60.0f * Mth.DEG_TO_RAD;
        target.legWeight = 1.0f;

        var runningRightLeg = new KinematicPlayerRig.SolvedPart(-1.9f, 12.0f, 0.0f, 0.6f, 0.0f, 0.0f);
        var solved = KinematicPlayerRig.solve(
                steveHead(), steveBody(), steveRightArm(), steveLeftArm(), runningRightLeg, steveLeftLeg(),
                target, 1.0f, 0.9f, false, false, false
        );

        assertEquals(0.6f, solved.rightLeg().xRot(), 1.0e-4f);
        assertEquals(12.0f, solved.rightLeg().y(), 1.0e-4f);
        assertEquals(0.0f, solved.rightLegBend().bendMagnitudeRad(), 1.0e-4f);
    }

    @Test
    void crouchingAndWingFlightPreserveEvaluatedWaistAndFlightLegs() {
        var crouchBody = new KinematicPlayerRig.SolvedPart(0.0f, 3.2f, 0.0f, 0.5f, 0.0f, 0.0f);
        var qCrouch = new Quaternionf().rotationZYX(0.0f, 0.0f, 0.5f);
        var crouchWaist = qCrouch.transform(new Vector3f(0.0f, KinematicPlayerRig.WAIST_Y, 0.0f)).add(0.0f, 3.2f, 0.0f);
        var crouchHead = new KinematicPlayerRig.SolvedPart(0.0f, 3.2f, 0.0f, 0.0f, 0.0f, 0.0f);
        var crouchRArm = new KinematicPlayerRig.SolvedPart(-5.0f, 5.2f, 0.0f, 0.0f, 0.0f, 0.0f);
        var crouchLArm = new KinematicPlayerRig.SolvedPart(5.0f, 5.2f, 0.0f, 0.0f, 0.0f, 0.0f);
        var crouchRLeg = new KinematicPlayerRig.SolvedPart(-1.9f, crouchWaist.y, crouchWaist.z, 0.0f, 0.0f, 0.0f);
        var crouchLLeg = new KinematicPlayerRig.SolvedPart(1.9f, crouchWaist.y, crouchWaist.z, 0.0f, 0.0f, 0.0f);

        var target = new KinematicPlayerRig.PoseTarget();
        target.torsoYaw = -26.0f * Mth.DEG_TO_RAD;
        target.torsoPitch = 12.0f * Mth.DEG_TO_RAD;
        target.rightArmX = -90.0f * Mth.DEG_TO_RAD;
        target.rightArmWeight = 1.0f;

        var solvedCrouch = KinematicPlayerRig.solve(
                crouchHead, crouchBody, crouchRArm, crouchLArm, crouchRLeg, crouchLLeg,
                target, 1.0f, 0.0f, false, false, false
        );
        var qFinalCrouch = new Quaternionf().rotationZYX(
                solvedCrouch.body().zRot(), solvedCrouch.body().yRot(), solvedCrouch.body().xRot());
        var newWaist = qFinalCrouch.transform(
                solvedCrouch.bodyBend().deformPoint(0.0f, KinematicPlayerRig.WAIST_Y, 0.0f, 0.0f, 0.0f, new Vector3f()))
                .add(solvedCrouch.body().x(), solvedCrouch.body().y(), solvedCrouch.body().z());
        assertEquals(0.0f, newWaist.distance(crouchWaist), 1.0e-3f);

        // WingFlight pose (airborneOrFlying = true): flight leg angles, positions, and knee bends remain untouched.
        var flightBody = new KinematicPlayerRig.SolvedPart(0.0f, 4.0f, -2.0f, 1.1f, 0.0f, 0.0f);
        var flightRLeg = new KinematicPlayerRig.SolvedPart(-1.9f, 14.0f, 6.0f, 0.35f, 0.0f, 0.08f);
        var flightLLeg = new KinematicPlayerRig.SolvedPart(1.9f, 14.0f, 6.0f, 0.42f, 0.0f, -0.08f);
        target.legWeight = 1.0f;
        target.rightLegX = -50.0f * Mth.DEG_TO_RAD;
        target.rightKneeBend = 80.0f * Mth.DEG_TO_RAD;
        target.pelvisY = 2.5f;

        var solvedFlight = KinematicPlayerRig.solve(
                crouchHead, flightBody, crouchRArm, crouchLArm, flightRLeg, flightLLeg,
                target, 1.0f, 0.0f, true, false, false
        );
        assertEquals(flightRLeg.xRot(), solvedFlight.rightLeg().xRot(), 1.0e-4f);
        assertEquals(flightLLeg.xRot(), solvedFlight.leftLeg().xRot(), 1.0e-4f);
        assertEquals(flightRLeg.y(), solvedFlight.rightLeg().y(), 1.0e-4f);
        assertEquals(0.0f, solvedFlight.rightLegBend().bendMagnitudeRad(), 1.0e-4f);
    }

    @Test
    void kineticBurstExhibitsAnticipationOvershootAndZeroReturn() {
        float windUp = MotionCurves.kineticBurst(0.08f, 0.16f, 0.34f, 0.62f, 0.25f, 0.14f);
        float peak = MotionCurves.kineticBurst(0.34f, 0.16f, 0.34f, 0.62f, 0.25f, 0.14f);
        float end = MotionCurves.kineticBurst(1.0f, 0.16f, 0.34f, 0.62f, 0.25f, 0.14f);
        assertTrue(windUp < 0.0f, "Anticipation should pull negative");
        assertTrue(peak > 1.05f, "Burst should overshoot past 1.0");
        assertEquals(0.0f, end, 1.0e-4f);
    }
}
