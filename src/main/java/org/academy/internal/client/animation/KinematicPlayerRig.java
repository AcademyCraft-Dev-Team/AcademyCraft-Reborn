package org.academy.internal.client.animation;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

/**
 * Zero-separation articulated forward-kinematic (FK) + Epic Fight-style curved-joint player rig solver.
 *
 * <p>Upgrades rigid vanilla {@link HumanoidModel} limbs with continuous multi-ring curved bending:</p>
 * <ul>
 *   <li><b>Waist/Spine</b>: Lower abdomen ({@code y in [9.5, 12]}) stays rigidly locked to the pelvis/hips,
 *       mid-waist ({@code y in [4.5, 9.5]}) curves smoothly in pitch/yaw/roll, and upper chest
 *       ({@code y in [0, 4.5]}) carries the neck (head) and both shoulder sockets with zero detachment.</li>
 *   <li><b>Arms/Elbows</b>: Upper arm + curved forward-flexing elbow ({@code 0..125 deg}) + progressive
 *       forearm pronation/supination twist, tracked by {@code PlayerModel.translateToHand}.</li>
 *   <li><b>Legs/Knees</b>: Thigh + curved backward-flexing knee ({@code 0..115 deg}) + shin with
 *       exact two-segment ground pinning so lunges and stomps plant solidly without floating or sliding.</li>
 * </ul>
 */
public final class KinematicPlayerRig {
    /** Anatomical waist/pelvis Y coordinate in vanilla HumanoidModel units (neck = 0, feet = 24). */
    public static final float WAIST_Y = 12.0f;
    public static final float LEG_LENGTH = 12.0f;

    // Anatomical safety clamps preventing unnatural self-intersection or socket gaps.
    public static final float MAX_TORSO_PITCH_POS = 32.0f * Mth.DEG_TO_RAD;
    public static final float MAX_TORSO_PITCH_NEG = -24.0f * Mth.DEG_TO_RAD;
    public static final float MAX_TORSO_YAW = 36.0f * Mth.DEG_TO_RAD;
    public static final float MAX_TORSO_ROLL = 14.0f * Mth.DEG_TO_RAD;
    public static final float MAX_PELVIS_XZ = 2.4f;
    public static final float MAX_PELVIS_Y_DOWN = 4.4f;
    public static final float MAX_PELVIS_Y_UP = -2.2f;

    private KinematicPlayerRig() {
    }

    /**
     * Target pose deltas in model space (radians for rotations, model pixels 1/16 block for pelvis offset).
     * Arm rotations are expressed in the upper-chest-local frame; leg rotations are in the pelvis frame.
     */
    public static final class PoseTarget {
        public float pelvisX;
        public float pelvisY;
        public float pelvisZ;

        public float torsoPitch;
        public float torsoYaw;
        public float torsoRoll;

        public float headPitchAdd;
        public float headYawAdd;
        public float headRollAdd;

        public float rightArmX;
        public float rightArmY;
        public float rightArmZ;
        public float rightElbowBend;
        public float rightForearmTwist;
        public float rightArmWeight;

        public float leftArmX;
        public float leftArmY;
        public float leftArmZ;
        public float leftElbowBend;
        public float leftForearmTwist;
        public float leftArmWeight;

        public float rightLegX;
        public float rightLegY;
        public float rightLegZ;
        public float rightKneeBend;

        public float leftLegX;
        public float leftLegY;
        public float leftLegZ;
        public float leftKneeBend;
        public float legWeight;

        /** Fraction of torso yaw/pitch counter-rotated by the head so eyes remain locked on target. */
        public float headLookStabilize = 0.78f;

        /** When true, applies two-segment bent-knee ground-pinning Y compensation while standing. */
        public boolean pinFeetToGround = true;

        public void reset() {
            pelvisX = pelvisY = pelvisZ = 0.0f;
            torsoPitch = torsoYaw = torsoRoll = 0.0f;
            headPitchAdd = headYawAdd = headRollAdd = 0.0f;
            rightArmX = rightArmY = rightArmZ = rightElbowBend = rightForearmTwist = rightArmWeight = 0.0f;
            leftArmX = leftArmY = leftArmZ = leftElbowBend = leftForearmTwist = leftArmWeight = 0.0f;
            rightLegX = rightLegY = rightLegZ = rightKneeBend = 0.0f;
            leftLegX = leftLegY = leftLegZ = leftKneeBend = 0.0f;
            legWeight = 0.0f;
            headLookStabilize = 0.78f;
            pinFeetToGround = true;
        }

        /** Mirrors left/right limbs, elbows, forearm twists, knees, and horizontal twist across the sagittal plane. */
        public void mirrorInPlace() {
            pelvisX = -pelvisX;
            torsoYaw = -torsoYaw;
            torsoRoll = -torsoRoll;
            headYawAdd = -headYawAdd;
            headRollAdd = -headRollAdd;

            float rx = rightArmX, ry = rightArmY, rz = rightArmZ, reb = rightElbowBend, rft = rightForearmTwist, rw = rightArmWeight;
            rightArmX = leftArmX;
            rightArmY = -leftArmY;
            rightArmZ = -leftArmZ;
            rightElbowBend = leftElbowBend;
            rightForearmTwist = -leftForearmTwist;
            rightArmWeight = leftArmWeight;

            leftArmX = rx;
            leftArmY = -ry;
            leftArmZ = -rz;
            leftElbowBend = reb;
            leftForearmTwist = -rft;
            leftArmWeight = rw;

            float rlx = rightLegX, rly = rightLegY, rlz = rightLegZ, rkb = rightKneeBend;
            rightLegX = leftLegX;
            rightLegY = -leftLegY;
            rightLegZ = -leftLegZ;
            rightKneeBend = leftKneeBend;

            leftLegX = rlx;
            leftLegY = -rly;
            leftLegZ = -rlz;
            leftKneeBend = rkb;
        }
    }

    /** Pure FK result for a single humanoid part, exposed for deterministic unit testing. */
    public record SolvedPart(float x, float y, float z, float xRot, float yRot, float zRot) {
    }

    /** Complete articulated rig result including both root transforms and curved-joint bend fields. */
    public record SolvedRig(
            SolvedPart head,
            SolvedPart body,
            SolvedPart rightArm,
            SolvedPart leftArm,
            SolvedPart rightLeg,
            SolvedPart leftLeg,
            JointBendField bodyBend,
            JointBendField rightArmBend,
            JointBendField leftArmBend,
            JointBendField rightLegBend,
            JointBendField leftLegBend
    ) {
    }

    /** Clears all transient curved bend fields on a HumanoidModel (player or armor). */
    public static void clearBends(HumanoidModel<?> model) {
        setPartBend(model.body, null);
        setPartBend(model.rightArm, null);
        setPartBend(model.leftArm, null);
        setPartBend(model.rightLeg, null);
        setPartBend(model.leftLeg, null);
    }

    /**
     * Applies the solved zero-separation articulated FK + curved-joint rig onto a live {@link HumanoidModel}
     * (player model and matching armor models alike).
     */
    public static void apply(
            HumanoidModel<?> model,
            PoseTarget target,
            float masterWeight,
            float walkSpeed,
            boolean airborneOrFlying,
            boolean skipRightArm,
            boolean skipLeftArm
    ) {
        float w = Mth.clamp(masterWeight, 0.0f, 1.0f);
        if (w <= 0.004f) {
            clearBends(model);
            return;
        }

        var solved = solve(
                capture(model.head),
                capture(model.body),
                capture(model.rightArm),
                capture(model.leftArm),
                capture(model.rightLeg),
                capture(model.leftLeg),
                target,
                w,
                walkSpeed,
                airborneOrFlying,
                skipRightArm,
                skipLeftArm
        );

        write(model.head, solved.head());
        write(model.body, solved.body());
        write(model.rightArm, solved.rightArm());
        write(model.leftArm, solved.leftArm());
        write(model.rightLeg, solved.rightLeg());
        write(model.leftLeg, solved.leftLeg());

        setPartBend(model.body, solved.bodyBend().isActive() ? solved.bodyBend() : null);
        setPartBend(model.rightArm, solved.rightArmBend().isActive() ? solved.rightArmBend() : null);
        setPartBend(model.leftArm, solved.leftArmBend().isActive() ? solved.leftArmBend() : null);
        setPartBend(model.rightLeg, solved.rightLegBend().isActive() ? solved.rightLegBend() : null);
        setPartBend(model.leftLeg, solved.leftLegBend().isActive() ? solved.leftLegBend() : null);
    }

    /** Pure, side-effect-free articulated FK + curved-joint solver usable at runtime and in headless unit tests. */
    public static SolvedRig solve(
            SolvedPart vanillaHead,
            SolvedPart vanillaBody,
            SolvedPart vanillaRightArm,
            SolvedPart vanillaLeftArm,
            SolvedPart vanillaRightLeg,
            SolvedPart vanillaLeftLeg,
            PoseTarget target,
            float masterWeight,
            float walkSpeed,
            boolean airborneOrFlying,
            boolean skipRightArm,
            boolean skipLeftArm
    ) {
        float w = Mth.clamp(masterWeight, 0.0f, 1.0f);
        // When airborne/wing-flying, preserve lower-body flight legs and pelvis 100% untouched.
        float standFactor = airborneOrFlying
                ? 0.0f
                : (1.0f - MotionCurves.smoothStep(Mth.clamp(walkSpeed / 0.22f, 0.0f, 1.0f)));
        float torsoScale = airborneOrFlying ? 0.50f : Mth.lerp(standFactor, 0.72f, 1.0f);

        float torsoPitch = Mth.clamp(target.torsoPitch * w * torsoScale, MAX_TORSO_PITCH_NEG, MAX_TORSO_PITCH_POS);
        float torsoYaw = Mth.clamp(target.torsoYaw * w * torsoScale, -MAX_TORSO_YAW, MAX_TORSO_YAW);
        float torsoRoll = Mth.clamp(target.torsoRoll * w * torsoScale, -MAX_TORSO_ROLL, MAX_TORSO_ROLL);

        float legBlend = airborneOrFlying ? 0.0f : Mth.clamp(target.legWeight * w * standFactor, 0.0f, 1.0f);
        float pelvisX = airborneOrFlying ? 0.0f : Mth.clamp(target.pelvisX * w * standFactor, -MAX_PELVIS_XZ, MAX_PELVIS_XZ);
        float pelvisZ = airborneOrFlying ? 0.0f : Mth.clamp(target.pelvisZ * w * standFactor, -MAX_PELVIS_XZ, MAX_PELVIS_XZ);
        float rawPelvisY = airborneOrFlying ? 0.0f : Mth.clamp(target.pelvisY * w * standFactor, MAX_PELVIS_Y_UP, MAX_PELVIS_Y_DOWN);

        // 1. Solve legs & curved knees first so ground pinning accounts for true two-segment bent-leg drop.
        Quaternionf qVanillaRLeg = eulerZYX(vanillaRightLeg.xRot(), vanillaRightLeg.yRot(), vanillaRightLeg.zRot());
        Quaternionf qVanillaLLeg = eulerZYX(vanillaLeftLeg.xRot(), vanillaLeftLeg.yRot(), vanillaLeftLeg.zRot());
        Quaternionf qTargetRLeg = eulerZYX(target.rightLegX, target.rightLegY, target.rightLegZ);
        Quaternionf qTargetLLeg = eulerZYX(target.leftLegX, target.leftLegY, target.leftLegZ);

        Vector3f rLegRot = toEulerZYX(slerpSafe(qVanillaRLeg, qTargetRLeg, legBlend));
        Vector3f lLegRot = toEulerZYX(slerpSafe(qVanillaLLeg, qTargetLLeg, legBlend));

        float rKneeBend = airborneOrFlying ? 0.0f : Mth.clamp(target.rightKneeBend * legBlend, 0.0f, JointBendField.MAX_KNEE_BEND_RAD);
        float lKneeBend = airborneOrFlying ? 0.0f : Mth.clamp(target.leftKneeBend * legBlend, 0.0f, JointBendField.MAX_KNEE_BEND_RAD);
        JointBendField rightLegBend = JointBendField.leg(rKneeBend);
        JointBendField leftLegBend = JointBendField.leg(lKneeBend);

        float pelvisY = rawPelvisY;
        if (target.pinFeetToGround && !airborneOrFlying && legBlend > 0.01f) {
            float rDrop = JointBendField.computeRenderedLegVerticalDrop(rLegRot.x, rLegRot.y, rLegRot.z, rightLegBend);
            float lDrop = JointBendField.computeRenderedLegVerticalDrop(lLegRot.x, lLegRot.y, lLegRot.z, leftLegBend);
            float plantedDrop = Math.max(rDrop, lDrop);
            float pinOffset = Mth.clamp(LEG_LENGTH - plantedDrop, 0.0f, 4.0f);
            pelvisY = Mth.clamp(Math.max(rawPelvisY, pinOffset), MAX_PELVIS_Y_UP, MAX_PELVIS_Y_DOWN);
        }

        // 2. Curved Waist/Spine Field anchored strictly at pelvis bottom (y = 12) in the base body frame!
        Quaternionf qBaseBody = eulerZYX(vanillaBody.xRot(), vanillaBody.yRot(), vanillaBody.zRot());
        Quaternionf qBaseBodyInv = new Quaternionf(qBaseBody).invert();

        JointBendField bodyBend = JointBendField.spine(torsoPitch, torsoYaw, torsoRoll);

        // Body part root moves only by pelvis offset; its local mesh curves from locked lower abdomen [9.5..12]
        // smoothly through mid-waist [4.5..9.5] to upper chest [0..4.5].
        Vector3f bodyPos = new Vector3f(
                vanillaBody.x() + pelvisX,
                vanillaBody.y() + pelvisY,
                vanillaBody.z() + pelvisZ
        );
        Vector3f bodyRot = toEulerZYX(qBaseBody);

        // Compute exact upper-chest attachment positions in base body local coordinates -> deformed curved spine!
        Vector3f localHead = qBaseBodyInv.transform(new Vector3f(
                vanillaHead.x() - vanillaBody.x(),
                vanillaHead.y() - vanillaBody.y(),
                vanillaHead.z() - vanillaBody.z()
        ));
        Vector3f localRSh = qBaseBodyInv.transform(new Vector3f(
                vanillaRightArm.x() - vanillaBody.x(),
                vanillaRightArm.y() - vanillaBody.y(),
                vanillaRightArm.z() - vanillaBody.z()
        ));
        Vector3f localLSh = qBaseBodyInv.transform(new Vector3f(
                vanillaLeftArm.x() - vanillaBody.x(),
                vanillaLeftArm.y() - vanillaBody.y(),
                vanillaLeftArm.z() - vanillaBody.z()
        ));

        Vector3f deformedHeadLocal = new Vector3f();
        Quaternionf qSpineNeck = new Quaternionf();
        bodyBend.evaluateSpineAttachment(localHead.x, localHead.y, localHead.z, deformedHeadLocal, qSpineNeck);

        Vector3f deformedRShLocal = new Vector3f();
        Quaternionf qSpineRSh = new Quaternionf();
        bodyBend.evaluateSpineAttachment(localRSh.x, localRSh.y, localRSh.z, deformedRShLocal, qSpineRSh);

        Vector3f deformedLShLocal = new Vector3f();
        Quaternionf qSpineLSh = new Quaternionf();
        bodyBend.evaluateSpineAttachment(localLSh.x, localLSh.y, localLSh.z, deformedLShLocal, qSpineLSh);

        Quaternionf qChestFinal = new Quaternionf(qBaseBody).mul(qSpineRSh).normalize();
        Quaternionf qWorldDelta = new Quaternionf(qChestFinal).mul(qBaseBodyInv).normalize();

        // 3. Head rides the deformed curved neck socket seamlessly; eyes counter-stabilize toward target.
        Vector3f headPos = qBaseBody.transform(deformedHeadLocal, new Vector3f()).add(bodyPos);
        float stab = Mth.clamp(target.headLookStabilize, 0.0f, 1.0f);
        float headXRot = vanillaHead.xRot() + torsoPitch * (1.0f - stab * 0.85f) + target.headPitchAdd * w;
        float headYRot = vanillaHead.yRot() + torsoYaw * (1.0f - stab) + target.headYawAdd * w;
        float headZRot = vanillaHead.zRot() + torsoRoll * 0.45f + target.headRollAdd * w;

        // 4. Right & Left Arms: shoulders ride the curved upper chest; elbows & forearm twist curve smoothly!
        float rArmW = skipRightArm ? 0.0f : Mth.clamp(target.rightArmWeight * w, 0.0f, 1.0f);
        float lArmW = skipLeftArm ? 0.0f : Mth.clamp(target.leftArmWeight * w, 0.0f, 1.0f);

        float rTuck = shoulderSocketTuck(target.rightArmX, target.rightArmZ, rArmW);
        float lTuck = shoulderSocketTuck(target.leftArmX, target.leftArmZ, lArmW);
        Vector3f rTuckWorld = qChestFinal.transform(new Vector3f(rTuck, 0.0f, 0.0f));
        Vector3f lTuckWorld = qChestFinal.transform(new Vector3f(-lTuck, 0.0f, 0.0f));

        Vector3f rArmPos = qBaseBody.transform(deformedRShLocal, new Vector3f()).add(bodyPos).add(rTuckWorld);
        Vector3f lArmPos = qBaseBody.transform(deformedLShLocal, new Vector3f()).add(bodyPos).add(lTuckWorld);

        Quaternionf qVanillaRArm = eulerZYX(vanillaRightArm.xRot(), vanillaRightArm.yRot(), vanillaRightArm.zRot());
        Quaternionf qVanillaLArm = eulerZYX(vanillaLeftArm.xRot(), vanillaLeftArm.yRot(), vanillaLeftArm.zRot());
        Quaternionf qIdleRArm = new Quaternionf(qWorldDelta).mul(qVanillaRArm).normalize();
        Quaternionf qIdleLArm = new Quaternionf(qWorldDelta).mul(qVanillaLArm).normalize();
        Quaternionf qTargetRArm = new Quaternionf(qChestFinal)
                .mul(eulerZYX(target.rightArmX, target.rightArmY, target.rightArmZ)).normalize();
        Quaternionf qTargetLArm = new Quaternionf(qChestFinal)
                .mul(eulerZYX(target.leftArmX, target.leftArmY, target.leftArmZ)).normalize();

        Vector3f rArmRot = toEulerZYX(slerpSafe(qIdleRArm, qTargetRArm, rArmW));
        Vector3f lArmRot = toEulerZYX(slerpSafe(qIdleLArm, qTargetLArm, lArmW));

        JointBendField rightArmBend = JointBendField.arm(
                target.rightElbowBend * rArmW,
                target.rightForearmTwist * rArmW
        );
        JointBendField leftArmBend = JointBendField.arm(
                target.leftElbowBend * lArmW,
                target.leftForearmTwist * lArmW
        );

        // 5. Right & Left Legs: hips stay 100% locked to lower abdomen bottom (zero waist/hip detachment!).
        SolvedPart solvedRLeg = new SolvedPart(
                vanillaRightLeg.x() + pelvisX,
                vanillaRightLeg.y() + pelvisY,
                vanillaRightLeg.z() + pelvisZ,
                rLegRot.x, rLegRot.y, rLegRot.z
        );
        SolvedPart solvedLLeg = new SolvedPart(
                vanillaLeftLeg.x() + pelvisX,
                vanillaLeftLeg.y() + pelvisY,
                vanillaLeftLeg.z() + pelvisZ,
                lLegRot.x, lLegRot.y, lLegRot.z
        );

        return new SolvedRig(
                new SolvedPart(headPos.x, headPos.y, headPos.z, headXRot, headYRot, headZRot),
                new SolvedPart(bodyPos.x, bodyPos.y, bodyPos.z, bodyRot.x, bodyRot.y, bodyRot.z),
                new SolvedPart(rArmPos.x, rArmPos.y, rArmPos.z, rArmRot.x, rArmRot.y, rArmRot.z),
                new SolvedPart(lArmPos.x, lArmPos.y, lArmPos.z, lArmRot.x, lArmRot.y, lArmRot.z),
                solvedRLeg,
                solvedLLeg,
                bodyBend,
                rightArmBend,
                leftArmBend,
                rightLegBend,
                leftLegBend
        );
    }

    /** Builds a rigid-body delta transform rotating around an evaluated world-space pivot plus pelvis offset. */
    public static Matrix4f buildPivotDeltaMatrix(
            Vector3f pivot,
            float pelvisX,
            float pelvisY,
            float pelvisZ,
            Quaternionf worldDeltaRotation
    ) {
        return new Matrix4f()
                .translation(pivot.x + pelvisX, pivot.y + pelvisY, pivot.z + pelvisZ)
                .rotate(worldDeltaRotation)
                .translate(-pivot.x, -pivot.y, -pivot.z);
    }

    /** Builds the rigid waist-pivoted torso transform in vanilla upright HumanoidModel coordinates. */
    public static Matrix4f buildWaistMatrix(float pelvisX, float pelvisY, float pelvisZ, Quaternionf torsoRotation) {
        return buildPivotDeltaMatrix(new Vector3f(0.0f, WAIST_Y, 0.0f), pelvisX, pelvisY, pelvisZ, torsoRotation);
    }

    private static float shoulderSocketTuck(float armX, float armZ, float weight) {
        if (weight <= 0.01f) return 0.0f;
        float elevation = Mth.clamp((Math.abs(armX) + Math.abs(armZ) * 0.7f) / Mth.PI, 0.0f, 1.0f);
        return elevation * 0.30f * weight;
    }

    private static Quaternionf eulerZYX(float xRot, float yRot, float zRot) {
        return new Quaternionf().rotationZYX(zRot, yRot, xRot);
    }

    private static Vector3f toEulerZYX(Quaternionf q) {
        return q.getEulerAnglesZYX(new Vector3f());
    }

    private static Quaternionf slerpSafe(Quaternionf from, Quaternionf to, float alpha) {
        if (alpha <= 0.0f) return new Quaternionf(from);
        if (alpha >= 1.0f) return new Quaternionf(to);
        Quaternionf b = new Quaternionf(to);
        if (from.dot(b) < 0.0f) {
            b.x = -b.x;
            b.y = -b.y;
            b.z = -b.z;
            b.w = -b.w;
        }
        return new Quaternionf(from).slerp(b, alpha).normalize();
    }

    private static void setPartBend(ModelPart part, @Nullable JointBendField field) {
        if ((Object) part instanceof ArticulatedPartAccess access) {
            access.academy$setBendField(field);
        }
    }

    private static SolvedPart capture(ModelPart part) {
        return new SolvedPart(part.x, part.y, part.z, part.xRot, part.yRot, part.zRot);
    }

    private static void write(ModelPart part, SolvedPart solved) {
        part.x = solved.x();
        part.y = solved.y();
        part.z = solved.z();
        part.xRot = solved.xRot();
        part.yRot = solved.yRot();
        part.zRot = solved.zRot();
    }
}
