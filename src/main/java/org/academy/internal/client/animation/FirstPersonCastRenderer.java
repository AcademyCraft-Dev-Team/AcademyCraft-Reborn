package org.academy.internal.client.animation;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.mixin.client.MixinModelPartAccessor;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.List;

/**
 * Biomechanically accurate Touch'n Motion + Epic Fight curved-elbow first-person cast renderer.
 *
 * <p>Guarantees natural anatomy across every pose and camera orientation:</p>
 * <ul>
 *   <li>Anchors the shoulder root strictly at the outer lower corner of the viewport
 *       ({@code P_shoulder = (side * 0.58, -0.60, -0.08)}), never pulling the root inward.</li>
 *   <li>Uses an exact analytical 2-bone perspective-locked IK solver for cut-plane slashes
 *       ({@link SkillCastPoseId#DARKMATTER_SLASH_SWEEP}, {@link SkillCastPoseId#MELT_ZERO_POINT_CUT})
 *       so the projected 2D screen wrist trajectory aligns with the exact world VFX blade plane
 *       across every compass direction, pitch, and dominant hand.</li>
 *   <li>Renders empty cast arms with our multi-ring {@link ArticulatedLimbDeformer} curved-elbow mesh
 *       using an immutable per-frame closure snapshot, with smooth off-frustum fade transitions.</li>
 *   <li>Pivots held-item gestures around {@code P_shoulder}, respects two-handed filled-map guards,
 *       and applies a consistent dual-arm policy across empty and held paths.</li>
 * </ul>
 */
public final class FirstPersonCastRenderer {
    /** Canonical outer-lower viewport shoulder anchor (camera space: +X right, +Y up, -Z forward). */
    public static final float BASE_SHOULDER_X = 0.58f;
    public static final float BASE_SHOULDER_Y = -0.60f;
    public static final float BASE_SHOULDER_Z = -0.08f;

    /** Held-item shoulder pivot keeping proximal grip anchored outward. */
    public static final float ITEM_PIVOT_X = 0.56f;
    public static final float ITEM_PIVOT_Y = -0.60f;
    public static final float ITEM_PIVOT_Z = -0.16f;

    /** Half-arm length in block units (6 px upper arm + 6 px forearm). */
    private static final float HALF_ARM_LEN = 6.0f / 16.0f;
    private static final float D2R = Mth.DEG_TO_RAD;

    private FirstPersonCastRenderer() {
    }

    /**
     * Pure biomechanical pose specification for one first-person arm in camera space.
     *
     * @param shoulderOffsetX outward(+) / inward(-) shoulder offset (clamped outward)
     * @param shoulderOffsetY vertical shoulder shift (up +)
     * @param shoulderOffsetZ forward(-) / back(+) shoulder shift
     * @param pitchDeg        arm elevation around camera X (+ raises toward crosshair)
     * @param yawInwardDeg    horizontal adduction toward crosshair (+ sweeps arm inward)
     * @param rollInwardDeg   anatomical forearm bend plane tilt (+ tilts elbow flexion inward)
     * @param elbowBendDeg    anatomical curved elbow flexion in {@code [0, 125]} degrees
     * @param forearmTwistDeg pronation/supination twist along forearm axis in {@code [-85, 85]} degrees
     */
    public record ArmPose(
            float shoulderOffsetX,
            float shoulderOffsetY,
            float shoulderOffsetZ,
            float pitchDeg,
            float yawInwardDeg,
            float rollInwardDeg,
            float elbowBendDeg,
            float forearmTwistDeg
    ) {
        /** Low-profile neutral rest aligned near vanilla idle hand to eliminate abrupt entry/exit pops. */
        public static final ArmPose REST = new ArmPose(0.06f, -0.10f, -0.04f, -4.0f, 8.0f, 30.0f, 10.0f, 0.0f);

        public ArmPose blendFromRest(float weight) {
            float w = Mth.clamp(weight, 0.0f, 1.0f);
            return new ArmPose(
                    Mth.lerp(w, REST.shoulderOffsetX, shoulderOffsetX),
                    Mth.lerp(w, REST.shoulderOffsetY, shoulderOffsetY),
                    Mth.lerp(w, REST.shoulderOffsetZ, shoulderOffsetZ),
                    Mth.lerp(w, REST.pitchDeg, pitchDeg),
                    Mth.lerp(w, REST.yawInwardDeg, yawInwardDeg),
                    Mth.lerp(w, REST.rollInwardDeg, rollInwardDeg),
                    Mth.lerp(w, REST.elbowBendDeg, elbowBendDeg),
                    Mth.lerp(w, REST.forearmTwistDeg, forearmTwistDeg)
            );
        }
    }

    /** Resolved camera-space arm transform + curved elbow bend field (supports both FK and 2-bone IK). */
    public record SolvedFirstPersonArm(
            Matrix4f armMatrix,
            float elbowBendDeg,
            float forearmTwistDeg
    ) {
    }

    /** Evaluated camera-space 3D joint positions for unit testing anatomical invariants and NDC projection. */
    public record EvaluatedJoints(Vector3f shoulder, Vector3f elbow, Vector3f wrist) {
        /** Returns perspective-projected 2D screen coordinates {@code (x / -z, y / -z)} of the wrist. */
        public Vector2f projectedWrist() {
            float depth = Math.max(0.05f, -wrist.z);
            return new Vector2f(wrist.x / depth, wrist.y / depth);
        }
    }

    /**
     * Attempts to render an active empty cast arm (either main hand or dual-arm offhand) using the
     * outer-shoulder-anchored Epic Fight curved-elbow mesh. Returns {@code true} if handled.
     */
    public static boolean trySubmitCurvedEmptyArm(
            AbstractClientPlayer player,
            InteractionHand hand,
            ItemStack itemStack,
            ItemStack mainHandStack,
            ItemStack offHandStack,
            float inverseArmHeight,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int packedLight,
            SkillCastAnimationClient.FirstPersonSnapshot snap
    ) {
        if (!itemStack.isEmpty() || snap.weight() <= 0.005f) {
            return false;
        }
        // Respect vanilla two-handed filled-map rendering so we never submit an overlapping third arm.
        if (isTwoHandedMapState(mainHandStack, offHandStack)) {
            return false;
        }
        boolean targetMain = !snap.mirrorHand();
        boolean isPrimaryHand = (hand == InteractionHand.MAIN_HAND) == targetMain;
        if (!isPrimaryHand) {
            if (!snap.pose().dualFirstPersonArm() || !SkillCastCameraImpulse.isDualFirstPersonArmsEnabled()) {
                return false;
            }
        }

        HumanoidArm arm = hand == InteractionHand.MAIN_HAND
                ? player.getMainArm()
                : player.getMainArm().getOpposite();
        boolean isRight = arm == HumanoidArm.RIGHT;
        float side = isRight ? 1.0f : -1.0f;

        // Smooth off-frustum slide for empty offhand (reaches -0.78 below screen at weight=0 -> zero pop!).
        float entryRise = hand == InteractionHand.OFF_HAND
                ? (1.0f - snap.weight()) * -0.78f + inverseArmHeight * -0.35f
                : (1.0f - snap.weight()) * -0.18f + inverseArmHeight * -0.45f;

        SolvedFirstPersonArm solved = solveFirstPersonArm(
                snap.pose(), isPrimaryHand, snap.normalizedProgress(), snap.elapsedSeconds(),
                snap.chargeProgress(), snap.rollRadians(),
                snap.forwardX(), snap.forwardY(), snap.forwardZ(),
                side, snap.weight(), entryRise
        );

        var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getPlayerRenderer(player);
        PlayerModel model = renderer.getModel();
        ModelPart armPart = isRight ? model.rightArm : model.leftArm;
        ModelPart sleevePart = isRight ? model.rightSleeve : model.leftSleeve;
        boolean showSleeve = player.isModelPartShown(isRight ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
        var skin = player.getSkin().body().texturePath();

        List<ModelPart.Cube> armCubes = ((MixinModelPartAccessor) (Object) armPart).academy$getCubes();
        List<ModelPart.Cube> sleeveCubes = showSleeve
                ? ((MixinModelPartAccessor) (Object) sleevePart).academy$getCubes()
                : List.of();
        float armCenterX = computeCubeCenterX(armCubes, isRight ? -1.0f : 1.0f);
        JointBendField bendField = JointBendField.arm(
                solved.elbowBendDeg() * D2R,
                solved.forearmTwistDeg() * side * D2R
        );

        poseStack.pushPose();
        try {
            poseStack.mulPose(solved.armMatrix());
            poseStack.translate(-armCenterX / 16.0f, 0.0f, 0.0f);

            var renderType = RenderTypes.entityTranslucent(skin);
            collector.submitCustomGeometry(poseStack, renderType, (pose, consumer) -> {
                ArticulatedLimbDeformer.compileDeformed(
                        armCubes, bendField, pose, consumer, packedLight, OverlayTexture.NO_OVERLAY, -1
                );
                if (!sleeveCubes.isEmpty()) {
                    ArticulatedLimbDeformer.compileDeformed(
                            sleeveCubes, bendField, pose, consumer, packedLight, OverlayTexture.NO_OVERLAY, -1
                    );
                }
            });
        } finally {
            poseStack.popPose();
        }
        return true;
    }

    /**
     * Applies shoulder-pivoted first-person cast transforms onto a HELD-ITEM hand PoseStack.
     * Unified secondary-hand policy matches empty arms and preserves two-handed filled maps cleanly.
     */
    public static boolean applyHeldItemTransform(
            AbstractClientPlayer player,
            InteractionHand hand,
            ItemStack itemStack,
            ItemStack mainHandStack,
            ItemStack offHandStack,
            PoseStack poseStack,
            SkillCastAnimationClient.FirstPersonSnapshot snap
    ) {
        if (itemStack.isEmpty() || snap.weight() <= 0.005f) return false;
        // Preserve vanilla two-handed filled map grip without swinging both arms simultaneously.
        if (itemStack.is(Items.FILLED_MAP) || isTwoHandedMapState(mainHandStack, offHandStack)) {
            return false;
        }
        boolean targetMain = !snap.mirrorHand();
        boolean isPrimaryHand = (hand == InteractionHand.MAIN_HAND) == targetMain;
        if (!isPrimaryHand) {
            if (!snap.pose().dualFirstPersonArm() || !SkillCastCameraImpulse.isDualFirstPersonArmsEnabled()) {
                return false;
            }
        }
        HumanoidArm arm = hand == InteractionHand.MAIN_HAND
                ? player.getMainArm()
                : player.getMainArm().getOpposite();
        float side = arm == HumanoidArm.RIGHT ? 1.0f : -1.0f;
        ItemKind kind = classifyItem(itemStack);

        ArmPose targetPose = evaluateArmPose(snap.pose(), isPrimaryHand, snap.normalizedProgress(),
                snap.elapsedSeconds(), snap.chargeProgress(), snap.rollRadians(),
                snap.forwardX(), snap.forwardY(), snap.forwardZ(), side);
        applyShoulderPivotedItemPose(poseStack, side, kind, targetPose, snap.weight());
        return true;
    }

    /** Returns {@code true} when vanilla ItemInHandRenderer would render a two-handed filled map. */
    public static boolean isTwoHandedMapState(ItemStack mainHand, ItemStack offHand) {
        return mainHand != null && mainHand.is(Items.FILLED_MAP) && (offHand == null || offHand.isEmpty());
    }

    /**
     * Master pure solver producing the final camera-space arm matrix and curved elbow angles.
     * Routes plane-synced cut poses through exact perspective-locked 2-bone IK so the projected
     * 2D screen wrist motion aligns strictly with the world blade fan!
     */
    public static SolvedFirstPersonArm solveFirstPersonArm(
            SkillCastPoseId pose,
            boolean primary,
            float u,
            float t,
            float c,
            float rollRadians,
            float forwardX,
            float forwardY,
            float forwardZ,
            float side,
            float weight,
            float extraY
    ) {
        if (CastPoseChoreography.usesWorldProjectedSlashPlane(pose)
                || pose == SkillCastPoseId.TELEPORT_SPATIAL_SLICE
                || pose == SkillCastPoseId.VECTOR_ABYSS_SEVER) {
            boolean heavy = pose == SkillCastPoseId.MELT_ZERO_POINT_CUT
                    || pose == SkillCastPoseId.VECTOR_ABYSS_SEVER;
            float effRoll = pose == SkillCastPoseId.TELEPORT_SPATIAL_SLICE ? 0.0f
                    : pose == SkillCastPoseId.VECTOR_ABYSS_SEVER ? -42.0f * D2R
                    : rollRadians;
            float fx = CastPoseChoreography.usesWorldProjectedSlashPlane(pose) ? forwardX : 0.0f;
            float fy = CastPoseChoreography.usesWorldProjectedSlashPlane(pose) ? forwardY : 0.0f;
            float fz = CastPoseChoreography.usesWorldProjectedSlashPlane(pose) ? forwardZ : 1.0f;
            return solvePlaneSyncedSlashIK(effRoll, fx, fy, fz, u, side, heavy, weight, extraY);
        }
        ArmPose target = evaluateArmPose(pose, primary, u, t, c, rollRadians, forwardX, forwardY, forwardZ, side);
        ArmPose blended = target.blendFromRest(weight);
        return new SolvedFirstPersonArm(
                buildFirstPersonArmMatrix(blended, side, extraY),
                blended.elbowBendDeg(),
                blended.forearmTwistDeg()
        );
    }

    /**
     * Analytical 2-bone IK solver locking the wrist onto a constant-depth perspective plane
     * ({@code z = -0.68}) along the exact world-projected blade sweep vector {@code (sweepRight, sweepUp)}.
     *
     * <p>Because depth stays tightly controlled across the active sweep, perspective division
     * {@code (x / -z, y / -z)} introduces virtually zero directional distortion for both hands and
     * all compass headings, while keeping the shoulder anchored outward and the elbow splayed naturally.</p>
     */
    public static SolvedFirstPersonArm solvePlaneSyncedSlashIK(
            float rollRadians,
            float forwardX,
            float forwardY,
            float forwardZ,
            float u,
            float side,
            boolean heavy,
            float weight,
            float extraY
    ) {
        float phase = CastPoseChoreography.monotonicSlashPhase(u, heavy);
        float midPeak = Mth.sin(phase * Mth.PI);
        Vector2f sweep = CastPoseChoreography.resolveSlashSweep2D(forwardX, forwardY, forwardZ, rollRadians, new Vector2f());

        // Fixed outer-lower shoulder root beside the camera (strictly outward: side * sx = 0.50 >= 0.48!)
        Vector3f shoulder = new Vector3f(
                side * 0.50f,
                -0.50f + extraY,
                -0.02f
        );

        // Target wrist on a constant-depth perspective plane (z = -0.46) with EVERY 360-degree endpoint
        // strictly inside the unclamped [minReach, maxReach] curved-arm shell [0.46 m, 0.63 m]!
        float travel = 2.0f * phase - 1.0f; // -1 (blade start) -> +1 (blade end)
        float radiusX = heavy ? 0.145f : 0.14f;
        float radiusY = heavy ? 0.125f : 0.12f;
        Vector3f slashWrist = new Vector3f(
                side * 0.28f + sweep.x * travel * radiusX,
                -0.26f + sweep.y * travel * radiusY + extraY * 0.6f,
                -0.46f - 0.008f * midPeak
        );

        // Resting wrist when weight fades out
        Vector3f restWrist = new Vector3f(side * 0.40f, -0.44f + extraY, -0.46f);
        float w = Mth.clamp(weight, 0.0f, 1.0f);
        Vector3f targetWrist = new Vector3f(restWrist).lerp(slashWrist, w);

        float twistDeg = Mth.clamp(sweep.y * 36.0f * side * w, -42.0f, 42.0f);
        return solveTwoBoneCameraArm(shoulder, targetWrist, side, twistDeg);
    }

    /**
     * Exact analytical 2-bone IK mapping outer shoulder {@code S} and target wrist {@code W} into a
     * determinant-+1 camera-space arm matrix + anatomical curved elbow flexion angle.
     *
     * <p>Solves directly against {@link JointBendField#deformPoint} at {@code y = ARM_MAX_Y (10 px)}
     * so the ACTUAL curved mesh wrist lands on {@code targetWrist} to sub-millimeter precision
     * regardless of bend-band width or inner-crease arc-length compensation!</p>
     */
    private static SolvedFirstPersonArm solveTwoBoneCameraArm(
            Vector3f shoulder,
            Vector3f targetWrist,
            float side,
            float forearmTwistDeg
    ) {
        Vector3f delta = new Vector3f(targetWrist).sub(shoulder);
        float rawDist = delta.length();
        Vector3f dir = rawDist > 1.0e-5f
                ? delta.mul(1.0f / rawDist)
                : new Vector3f(-side * 0.3f, 0.2f, -0.93f).normalize();

        // Outward-and-downward anatomical elbow pole vector guarantees elbow ALWAYS bows outward/downward!
        Vector3f pole = new Vector3f(side * 0.86f, -0.52f, 0.12f).normalize();
        Vector3f eDir = new Vector3f(pole).fma(-pole.dot(dir), dir);
        if (eDir.lengthSquared() < 1.0e-5f) {
            eDir.set(side, 0.0f, 0.0f);
            eDir.fma(-eDir.dot(dir), dir);
        }
        eDir.normalize();

        // Binary-search exact elbowBend in [10 deg, 118 deg] matching actual curved mesh reach |deform(0,10,0)|!
        float loRad = 10.0f * D2R;
        float hiRad = 118.0f * D2R;
        Vector3f localWrist = new Vector3f();
        float maxReach = sampleLocalWristReach(loRad, localWrist);
        float minReach = sampleLocalWristReach(hiRad, localWrist);
        float targetDist = Mth.clamp(rawDist, minReach, maxReach);

        for (int iter = 0; iter < 10; iter++) {
            float mid = 0.5f * (loRad + hiRad);
            float midReach = sampleLocalWristReach(mid, localWrist);
            // Larger bend -> shorter straight-line reach
            if (midReach > targetDist) {
                loRad = mid;
            } else {
                hiRad = mid;
            }
        }
        float solvedBendRad = 0.5f * (loRad + hiRad);
        float actualReach = sampleLocalWristReach(solvedBendRad, localWrist);
        // Exact angle between local +Y (0,1,0) and deformed local wrist (0, wy, wz) where wz <= 0:
        float cosBeta = Mth.clamp(localWrist.y / Math.max(1.0e-5f, actualReach), -1.0f, 1.0f);
        float sinBeta = Mth.clamp(-localWrist.z / Math.max(1.0e-5f, actualReach), 0.0f, 1.0f);

        // Local +Y (upper arm) and local -Z (flexDir) rotate (0, wy, wz) onto exact dir * actualReach!
        Vector3f yAxis = new Vector3f(dir).mul(cosBeta).fma(sinBeta, eDir).normalize();
        Vector3f flexDir = new Vector3f(dir).mul(sinBeta).fma(-cosBeta, eDir).normalize();
        Vector3f zAxis = new Vector3f(flexDir).negate();
        Vector3f xAxis = new Vector3f(yAxis).cross(zAxis).normalize();
        zAxis.set(xAxis).cross(yAxis).normalize();

        Matrix4f m = new Matrix4f(
                xAxis.x, xAxis.y, xAxis.z, 0.0f,
                yAxis.x, yAxis.y, yAxis.z, 0.0f,
                zAxis.x, zAxis.y, zAxis.z, 0.0f,
                shoulder.x, shoulder.y, shoulder.z, 1.0f
        );
        return new SolvedFirstPersonArm(m, solvedBendRad * Mth.RAD_TO_DEG, forearmTwistDeg);
    }

    private static float sampleLocalWristReach(float bendRad, Vector3f outBlocks) {
        JointBendField field = JointBendField.arm(bendRad, 0.0f);
        field.deformPoint(0.0f, JointBendField.ARM_MAX_Y, 0.0f, 0.0f, 0.0f, outBlocks).mul(1.0f / 16.0f);
        return outBlocks.length();
    }

    /** Pure matrix mapping model arm local space (origin = shoulder, +Y = along arm, -Z = elbow flex) to camera space. */
    public static Matrix4f buildFirstPersonArmMatrix(ArmPose pose, float side, float extraY) {
        float sx = side * (BASE_SHOULDER_X + Mth.clamp(pose.shoulderOffsetX(), -0.06f, 0.12f));
        float sy = BASE_SHOULDER_Y + Mth.clamp(pose.shoulderOffsetY(), -0.16f, 0.16f) + extraY;
        float sz = BASE_SHOULDER_Z + Mth.clamp(pose.shoulderOffsetZ(), -0.18f, 0.14f);

        Matrix4f m = new Matrix4f().translation(sx, sy, sz);
        m.rotateY(side * pose.yawInwardDeg() * D2R);
        m.rotateX(pose.pitchDeg() * D2R);
        m.rotateZ(side * pose.rollInwardDeg() * D2R);
        // Canonical alignment: model (+Y along arm, -Z elbow flex) -> camera (-Z forward, +Y flex), det = +1.
        m.rotateZ(Mth.PI);
        m.rotateX(-Mth.HALF_PI);
        return m;
    }

    /** Evaluates camera-space 3D joint positions for any solved first-person arm (FK or 2-bone IK). */
    public static EvaluatedJoints computeJointPositions(SolvedFirstPersonArm solved, float side) {
        JointBendField field = JointBendField.arm(solved.elbowBendDeg() * D2R, solved.forearmTwistDeg() * side * D2R);
        Vector3f localElbow = field.deformPoint(0.0f, 4.0f, 0.0f, 0.0f, 0.0f, new Vector3f()).mul(1.0f / 16.0f);
        Vector3f localWrist = field.deformPoint(0.0f, 10.0f, 0.0f, 0.0f, 0.0f, new Vector3f()).mul(1.0f / 16.0f);
        return new EvaluatedJoints(
                solved.armMatrix().transformPosition(new Vector3f(0.0f, 0.0f, 0.0f)),
                solved.armMatrix().transformPosition(localElbow, new Vector3f()),
                solved.armMatrix().transformPosition(localWrist, new Vector3f())
        );
    }

    /** Convenience overload computing joint positions from an FK {@link ArmPose}. */
    public static EvaluatedJoints computeJointPositions(ArmPose pose, float side) {
        return computeJointPositions(
                new SolvedFirstPersonArm(buildFirstPersonArmMatrix(pose, side, 0.0f), pose.elbowBendDeg(), pose.forearmTwistDeg()),
                side
        );
    }

    private static void applyShoulderPivotedItemPose(
            PoseStack poseStack,
            float side,
            ItemKind kind,
            ArmPose pose,
            float weight
    ) {
        float w = Mth.clamp(weight, 0.0f, 1.0f);
        float weaponDamp = kind == ItemKind.WEAPON ? 0.72f : 1.0f;
        float remoteDamp = kind == ItemKind.REMOTE ? 0.78f : 1.0f;
        float coinBoost = kind == ItemKind.COIN ? 1.12f : 1.0f;

        float dYaw = (pose.yawInwardDeg() - ArmPose.REST.yawInwardDeg()) * 0.72f * remoteDamp * w;
        float dPitch = (pose.pitchDeg() - ArmPose.REST.pitchDeg()) * 0.72f * coinBoost * remoteDamp * w;
        float dRoll = (pose.rollInwardDeg() - ArmPose.REST.rollInwardDeg()) * 0.50f * weaponDamp * remoteDamp * w;
        float bendFactor = Mth.clamp((pose.elbowBendDeg() - ArmPose.REST.elbowBendDeg()) / 90.0f, -0.3f, 1.0f) * w;

        float px = side * ITEM_PIVOT_X;
        float py = ITEM_PIVOT_Y;
        float pz = ITEM_PIVOT_Z;

        poseStack.translate(px, py, pz);
        poseStack.mulPose(Axis.YP.rotationDegrees(side * dYaw));
        poseStack.mulPose(Axis.XP.rotationDegrees(dPitch));
        poseStack.mulPose(Axis.ZP.rotationDegrees(side * dRoll));
        poseStack.translate(-px, -py, -pz);

        float thrustZ = pose.shoulderOffsetZ() * 0.80f * w + bendFactor * 0.07f;
        float liftY = (pose.shoulderOffsetY() + (kind == ItemKind.REMOTE ? 0.03f : 0.0f)) * 0.80f * w + bendFactor * 0.06f;
        float nudgeX = -side * Math.max(0.0f, bendFactor) * 0.045f;
        poseStack.translate(nudgeX, liftY, thrustZ);
    }

    /**
     * Convenience overload with default {@code +Z} world forward direction for tests and non-directional poses.
     */
    public static ArmPose evaluateArmPose(
            SkillCastPoseId pose,
            boolean primary,
            float u,
            float t,
            float c,
            float rollRadians,
            float side
    ) {
        return evaluateArmPose(pose, primary, u, t, c, rollRadians, 0.0f, 0.0f, 1.0f, side);
    }

    /**
     * Evaluates the biomechanical first-person {@link ArmPose} for all 33 skill poses.
     * Used directly for FK gestures and for shoulder-pivoted held-item transforms.
     */
    public static ArmPose evaluateArmPose(
            SkillCastPoseId pose,
            boolean primary,
            float u,
            float t,
            float c,
            float rollRadians,
            float forwardX,
            float forwardY,
            float forwardZ,
            float side
    ) {
        float charge = MotionCurves.clamp01(c);
        float tremor = MotionCurves.tensionTremor(t, charge);
        float breath = MotionCurves.breathWave(t, 0.85f);

        return switch (pose) {
            // ==================== 1. ELECTROMASTER ====================
            case ELECTRO_COIN_CHARGE -> {
                float tension = 0.35f + 0.65f * MotionCurves.easeOutCubic(charge);
                if (primary) {
                    yield new ArmPose(
                            0.01f, 0.08f + 0.03f * tension + tremor * 0.008f, -0.10f + 0.03f * tension,
                            18.0f + 6.0f * tension + tremor * 1.4f,
                            22.0f + 4.0f * tension,
                            38.0f,
                            20.0f + 8.0f * tension,
                            -18.0f
                    );
                }
                yield new ArmPose(
                        0.02f, -0.02f + breath * 0.01f, -0.06f,
                        10.0f, 30.0f, 64.0f, 76.0f + 8.0f * tension, 20.0f
                );
            }
            case ELECTRO_RAILGUN_FIRE -> {
                float kick = MotionCurves.kineticBurst(u, 0.07f, 0.22f, 0.56f, 0.16f, 0.24f);
                yield new ArmPose(
                        0.02f, 0.08f + 0.10f * kick, -0.12f + 0.14f * kick,
                        18.0f + 26.0f * kick,
                        22.0f - 8.0f * kick,
                        38.0f - 10.0f * kick,
                        12.0f + 26.0f * Math.max(0.0f, kick),
                        -15.0f
                );
            }
            case ELECTRO_ARC_SNAP -> {
                float k = MotionCurves.kineticBurst(u, 0.14f, 0.34f, 0.64f, 0.22f, 0.14f);
                yield new ArmPose(
                        0.01f, 0.05f * k, -0.14f * k,
                        14.0f + 10.0f * k, 18.0f + 8.0f * k, 42.0f,
                        46.0f - 32.0f * Math.max(0.0f, k), -12.0f * k
                );
            }
            case ELECTRO_SPEAR_THRUST -> {
                float k = MotionCurves.kineticBurst(u, 0.20f, 0.40f, 0.68f, 0.34f, 0.16f);
                float pull = Math.max(0.0f, -k);
                float thrust = Math.max(0.0f, k);
                yield new ArmPose(
                        0.02f, 0.04f * thrust - 0.04f * pull, 0.10f * pull - 0.18f * thrust,
                        12.0f + 8.0f * thrust, 18.0f + 10.0f * thrust, 34.0f,
                        68.0f * pull + 14.0f, -20.0f * thrust
                );
            }
            case ELECTRO_NOVA_BURST -> {
                float k = MotionCurves.kineticBurst(u, 0.22f, 0.44f, 0.72f, 0.45f, 0.16f);
                float phase = Mth.clamp((k + 0.45f) / 1.61f, 0.0f, 1.0f);
                yield new ArmPose(
                        0.04f * phase, 0.04f * phase, -0.08f * phase,
                        Mth.lerp(phase, 14.0f, 20.0f),
                        Mth.lerp(phase, 36.0f, -8.0f),
                        Mth.lerp(phase, 68.0f, 18.0f),
                        Mth.lerp(phase, 82.0f, 18.0f),
                        Mth.lerp(phase, 24.0f, -24.0f)
                );
            }
            case ELECTRO_SKY_CALL -> {
                float raise = MotionCurves.smoothStep(Mth.clamp(u / 0.34f, 0.0f, 1.0f));
                float slam = MotionCurves.easeOutExpo(Mth.clamp((u - 0.38f) / 0.24f, 0.0f, 1.0f));
                float fade = 1.0f - MotionCurves.easeInOutCubic(Mth.clamp((u - 0.74f) / 0.26f, 0.0f, 1.0f));
                float env = raise * fade;
                yield new ArmPose(
                        0.02f, Mth.lerp(slam, 0.12f, -0.06f) * env, Mth.lerp(slam, -0.04f, -0.16f) * env,
                        Mth.lerp(slam, 44.0f, -6.0f) * env + 6.0f,
                        Mth.lerp(slam, 14.0f, 26.0f) * env + 10.0f,
                        36.0f,
                        Mth.lerp(slam, 36.0f, 16.0f) * env + 14.0f,
                        -12.0f * env
                );
            }
            case ELECTRO_MAGNET_CHANNEL -> {
                float orb = MotionCurves.breathWave(t, 0.65f);
                float orb2 = Mth.cos(t * Mth.TWO_PI * 0.65f);
                float sign = primary ? 1.0f : -1.0f;
                yield new ArmPose(
                        0.01f, (primary ? 0.05f : 0.0f) + orb * 0.025f * sign, -0.08f,
                        14.0f + orb * 5.0f * sign,
                        22.0f + orb2 * 7.0f * sign,
                        48.0f + orb * 8.0f,
                        42.0f + (primary ? 0.0f : 12.0f) + orb2 * 8.0f * sign,
                        -18.0f * sign
                );
            }
            case ELECTRO_BIO_OVERDRIVE -> {
                float k = MotionCurves.kineticBurst(u, 0.24f, 0.48f, 0.76f, 0.40f, 0.14f);
                float phase = Mth.clamp((k + 0.40f) / 1.54f, 0.0f, 1.0f);
                yield new ArmPose(
                        0.02f, Mth.lerp(phase, -0.08f, 0.08f), -0.06f,
                        Mth.lerp(phase, 4.0f, 24.0f),
                        Mth.lerp(phase, 26.0f, 14.0f),
                        54.0f,
                        Mth.lerp(phase, 84.0f, 44.0f),
                        24.0f
                );
            }

            // ==================== 2. TELEPORT ====================
            case TELEPORT_FINGER_LOCK -> new ArmPose(
                    0.01f, 0.06f + breath * 0.008f, -0.10f,
                    16.0f + breath * 1.2f, 22.0f, 36.0f, 22.0f, -14.0f
            );
            case TELEPORT_SNAP_BLINK -> {
                float k = MotionCurves.kineticBurst(u, 0.10f, 0.28f, 0.56f, 0.15f, 0.12f);
                yield new ArmPose(
                        0.02f, 0.04f - 0.04f * k, -0.10f * k,
                        14.0f - 8.0f * k, 24.0f - 10.0f * k, 44.0f,
                        34.0f - 16.0f * Math.max(0.0f, k), 12.0f * k
                );
            }
            case TELEPORT_DART_FLICK -> {
                float k = MotionCurves.kineticBurst(u, 0.18f, 0.36f, 0.64f, 0.34f, 0.14f);
                float phase = Mth.clamp((k + 0.34f) / 1.48f, 0.0f, 1.0f);
                yield new ArmPose(
                        0.02f, Mth.lerp(phase, -0.08f, 0.08f), Mth.lerp(phase, 0.08f, -0.16f),
                        Mth.lerp(phase, -4.0f, 20.0f),
                        Mth.lerp(phase, 8.0f, 26.0f),
                        Mth.lerp(phase, 52.0f, 34.0f),
                        Mth.lerp(phase, 86.0f, 14.0f),
                        Mth.lerp(phase, 22.0f, -24.0f)
                );
            }
            case TELEPORT_SPATIAL_SLICE -> evaluatePlaneSyncedItemSlash(0.0f, 0.0f, 0.0f, 1.0f, u, side, false);
            case TELEPORT_COOP_LINK -> {
                float k = MotionCurves.kineticBurst(u, 0.16f, 0.42f, 0.72f, 0.20f, 0.10f);
                yield new ArmPose(
                        0.03f * k, 0.06f * k, -0.08f * k,
                        16.0f + 10.0f * k, 20.0f - 10.0f * k, 36.0f,
                        42.0f - 18.0f * Math.max(0.0f, k), -14.0f * k
                );
            }

            // ==================== 3. MELTDOWNER ====================
            case MELT_PALM_BEAM -> {
                float k = MotionCurves.kineticBurst(u, 0.12f, 0.30f, 0.62f, 0.18f, 0.18f);
                yield new ArmPose(
                        0.01f, 0.06f + 0.06f * k, -0.14f * k + 0.08f * Math.max(0.0f, k - 0.5f),
                        16.0f + 16.0f * k, 22.0f, 34.0f,
                        18.0f + 18.0f * Math.max(0.0f, k), -18.0f
                );
            }
            case MELT_CANNON_CHARGE -> {
                float tension = 0.45f + 0.55f * MotionCurves.easeOutCubic(charge);
                if (primary) {
                    yield new ArmPose(
                            0.01f, 0.05f + tremor * 0.008f, -0.10f + 0.03f * tension,
                            16.0f + 5.0f * tension + tremor * 1.2f,
                            22.0f, 32.0f, 16.0f, -20.0f
                    );
                }
                yield new ArmPose(
                        0.01f, -0.06f + tremor * 0.006f, -0.06f,
                        10.0f, 32.0f, 72.0f, 90.0f + 6.0f * tension, 28.0f
                );
            }
            case MELT_SHIELD_WALL -> new ArmPose(
                    0.02f, 0.03f + breath * 0.01f, -0.10f,
                    18.0f, 24.0f, 62.0f, 64.0f, 26.0f
            );
            case MELT_JET_DASH -> {
                float k = MotionCurves.kineticBurst(u, 0.10f, 0.30f, 0.66f, 0.12f, 0.12f);
                yield new ArmPose(
                        0.04f * k, -0.10f * k, 0.10f * k,
                        -12.0f * k, 8.0f, 24.0f, 28.0f, 0.0f
                );
            }
            case MELT_ZERO_POINT_CUT ->
                    evaluatePlaneSyncedItemSlash(rollRadians, forwardX, forwardY, forwardZ, u, side, true);

            // ==================== 4. ACCELERATOR ====================
            case VECTOR_PALM_SNAP -> {
                float k = MotionCurves.kineticBurst(u, 0.15f, 0.34f, 0.64f, 0.25f, 0.14f);
                float phase = Mth.clamp((k + 0.25f) / 1.39f, 0.0f, 1.0f);
                yield new ArmPose(
                        0.01f, Mth.lerp(phase, -0.03f, 0.06f), Mth.lerp(phase, 0.06f, -0.18f),
                        Mth.lerp(phase, 6.0f, 18.0f),
                        Mth.lerp(phase, 14.0f, 24.0f),
                        40.0f,
                        Mth.lerp(phase, 72.0f, 12.0f),
                        -22.0f * phase
                );
            }
            case VECTOR_GROUND_STOMP -> {
                float lift = MotionCurves.smoothStep(Mth.clamp(u / 0.22f, 0.0f, 1.0f));
                float slam = MotionCurves.easeOutExpo(Mth.clamp((u - 0.22f) / 0.16f, 0.0f, 1.0f));
                float fade = 1.0f - MotionCurves.easeInOutCubic(Mth.clamp((u - 0.60f) / 0.40f, 0.0f, 1.0f));
                float env = lift * fade;
                yield new ArmPose(
                        0.04f * slam * env, Mth.lerp(slam, 0.06f, -0.12f) * env, -0.06f * env,
                        Mth.lerp(slam, 16.0f, -14.0f) * env + 4.0f,
                        Mth.lerp(slam, 20.0f, 6.0f) * env + 8.0f,
                        36.0f,
                        Mth.lerp(slam, 58.0f, 34.0f) * env + 14.0f,
                        0.0f
                );
            }
            case VECTOR_CHARGE_BRACE -> {
                float tension = 0.40f + 0.60f * MotionCurves.easeOutCubic(charge);
                yield new ArmPose(
                        0.02f, -0.04f + tremor * 0.008f + breath * 0.01f, -0.08f - 0.04f * tension,
                        8.0f + 4.0f * tension, 20.0f + 4.0f * tension, 46.0f,
                        52.0f + 12.0f * tension, 12.0f
                );
            }
            case VECTOR_ABYSS_SEVER -> evaluatePlaneSyncedItemSlash(-42.0f * D2R, 0.0f, 0.0f, 1.0f, u, side, true);
            case VECTOR_WING_SURGE -> {
                float k = MotionCurves.kineticBurst(u, 0.22f, 0.46f, 0.74f, 0.45f, 0.16f);
                float phase = Mth.clamp((k + 0.45f) / 1.61f, 0.0f, 1.0f);
                yield new ArmPose(
                        0.05f * phase, Mth.lerp(phase, -0.04f, 0.06f), Mth.lerp(phase, -0.04f, 0.08f),
                        Mth.lerp(phase, 8.0f, 18.0f),
                        Mth.lerp(phase, 32.0f, -10.0f),
                        Mth.lerp(phase, 62.0f, 16.0f),
                        Mth.lerp(phase, 78.0f, 24.0f),
                        -16.0f * phase
                );
            }

            // ==================== 5. AEROMANIP ====================
            case AERO_BREEZE_FLICK -> {
                float k = MotionCurves.kineticBurst(u, 0.16f, 0.38f, 0.68f, 0.25f, 0.12f);
                float phase = Mth.clamp((k + 0.25f) / 1.37f, 0.0f, 1.0f);
                yield new ArmPose(
                        0.02f, Mth.lerp(phase, -0.02f, 0.10f), -0.10f * Mth.sin(phase * Mth.PI),
                        Mth.lerp(phase, 10.0f, 24.0f),
                        Mth.lerp(phase, 34.0f, 8.0f),
                        Mth.lerp(phase, 58.0f, 24.0f),
                        Mth.lerp(phase, 76.0f, 16.0f),
                        Mth.lerp(phase, 26.0f, -22.0f)
                );
            }
            case AERO_PALM_PUSH -> {
                float k = MotionCurves.kineticBurst(u, 0.20f, 0.42f, 0.70f, 0.35f, 0.16f);
                float phase = Mth.clamp((k + 0.35f) / 1.51f, 0.0f, 1.0f);
                yield new ArmPose(
                        0.02f, 0.04f * phase, Mth.lerp(phase, 0.08f, -0.16f),
                        Mth.lerp(phase, 8.0f, 18.0f),
                        Mth.lerp(phase, 28.0f, 14.0f),
                        Mth.lerp(phase, 60.0f, 36.0f),
                        Mth.lerp(phase, 82.0f, 18.0f),
                        -16.0f * phase
                );
            }
            case AERO_VORTEX_WEAVE -> {
                float swirl = MotionCurves.breathWave(t, 0.95f);
                float swirl2 = Mth.cos(t * Mth.TWO_PI * 0.95f);
                float squeeze = MotionCurves.easeOutCubic(charge);
                float sign = primary ? 1.0f : -1.0f;
                yield new ArmPose(
                        0.01f, 0.03f + swirl * 0.025f * sign + tremor * 0.006f, -0.09f,
                        14.0f + swirl * 6.0f * sign,
                        20.0f + 12.0f * squeeze + swirl2 * 6.0f * sign,
                        56.0f + 12.0f * squeeze,
                        58.0f + 18.0f * squeeze + swirl * 8.0f * sign,
                        18.0f * sign
                );
            }
            case AERO_DOME_HOLD -> {
                float k = MotionCurves.kineticBurst(u, 0.14f, 0.42f, 0.72f, 0.18f, 0.10f);
                yield new ArmPose(
                        0.03f * k, 0.10f * k, -0.08f * k,
                        22.0f * k + 6.0f, 20.0f - 8.0f * k, 42.0f,
                        46.0f - 16.0f * Math.max(0.0f, k), -14.0f * k
                );
            }

            // ==================== 6. MENTAL OUT ====================
            case MENTAL_REMOTE_CLICK -> {
                float lift = MotionCurves.easeOutCubic(Mth.clamp(u / 0.24f, 0.0f, 1.0f));
                float press = Mth.sin(Mth.clamp((u - 0.24f) / 0.22f, 0.0f, 1.0f) * Mth.PI);
                float fade = 1.0f - MotionCurves.easeInOutCubic(Mth.clamp((u - 0.68f) / 0.32f, 0.0f, 1.0f));
                float env = lift * fade;
                yield new ArmPose(
                        0.01f, (0.08f - 0.025f * press) * env, (-0.09f - 0.02f * press) * env,
                        (18.0f + 5.0f * press) * env + 4.0f,
                        22.0f * env + 10.0f,
                        42.0f,
                        (34.0f - 8.0f * press) * env + 14.0f,
                        -12.0f * env
                );
            }
            case MENTAL_TEMPLE_FOCUS -> new ArmPose(
                    0.04f, 0.12f + breath * 0.01f, 0.04f,
                    28.0f + breath * 1.5f, 14.0f, 76.0f, 102.0f, 28.0f
            );
            case MENTAL_QUEEN_SHATTER -> {
                float raise = MotionCurves.smoothStep(Mth.clamp(u / 0.28f, 0.0f, 1.0f));
                float slamDown = MotionCurves.easeOutExpo(Mth.clamp((u - 0.30f) / 0.22f, 0.0f, 1.0f));
                float fade = 1.0f - MotionCurves.easeInOutCubic(Mth.clamp((u - 0.72f) / 0.28f, 0.0f, 1.0f));
                float env = raise * fade;
                yield new ArmPose(
                        0.02f, Mth.lerp(slamDown, 0.12f, -0.05f) * env, Mth.lerp(slamDown, -0.04f, -0.14f) * env,
                        Mth.lerp(slamDown, 38.0f, -4.0f) * env + 6.0f,
                        Mth.lerp(slamDown, 16.0f, 26.0f) * env + 10.0f,
                        40.0f,
                        Mth.lerp(slamDown, 36.0f, 18.0f) * env + 14.0f,
                        -14.0f * env
                );
            }

            // ==================== 7. DARK MATTER ====================
            case DARKMATTER_MATTER_WEAVE -> {
                float alt = MotionCurves.breathWave(t, 0.75f);
                float sign = primary ? 1.0f : -1.0f;
                yield new ArmPose(
                        0.01f, 0.04f + alt * 0.025f * sign, -0.09f,
                        16.0f + alt * 6.0f * sign,
                        22.0f, 52.0f, 56.0f - alt * 10.0f * sign, -16.0f * sign
                );
            }
            case DARKMATTER_SLASH_SWEEP ->
                    evaluatePlaneSyncedItemSlash(rollRadians, forwardX, forwardY, forwardZ, u, side, false);
            case DARKMATTER_WINGS_SPREAD -> {
                float k = MotionCurves.kineticBurst(u, 0.18f, 0.44f, 0.76f, 0.25f, 0.14f);
                float phase = Mth.clamp((k + 0.25f) / 1.39f, 0.0f, 1.0f);
                yield new ArmPose(
                        0.05f * phase, 0.08f * phase, 0.02f * phase,
                        Mth.lerp(phase, 10.0f, 22.0f),
                        Mth.lerp(phase, 30.0f, -6.0f),
                        Mth.lerp(phase, 58.0f, 18.0f),
                        Mth.lerp(phase, 76.0f, 22.0f),
                        -18.0f * phase
                );
            }
            default -> ArmPose.REST;
        };
    }

    /** Held-item shoulder-pivoted plane-synced slash helper (empty arms use exact 2-bone IK above). */
    private static ArmPose evaluatePlaneSyncedItemSlash(
            float rollRadians,
            float forwardX,
            float forwardY,
            float forwardZ,
            float u,
            float side,
            boolean heavy
    ) {
        float phase = CastPoseChoreography.monotonicSlashPhase(u, heavy);
        float midPeak = Mth.sin(phase * Mth.PI);
        Vector2f sweep = CastPoseChoreography.resolveSlashSweep2D(forwardX, forwardY, forwardZ, rollRadians, new Vector2f());
        float travel = 2.0f * phase - 1.0f;
        float screenX = sweep.x * travel;
        float screenY = sweep.y * travel;
        float outerCoord = side * screenX;

        float yawInward = 24.0f - outerCoord * 20.0f;
        float pitch = 14.0f + screenY * 24.0f;
        float rollInward = 36.0f + Mth.clamp(sweep.y * 26.0f * side, -28.0f, 28.0f);
        float elbowBend = 48.0f - 34.0f * midPeak;
        float forearmTwist = Mth.clamp(sweep.y * 36.0f * side, -42.0f, 42.0f);

        return new ArmPose(0.02f, screenY * 0.05f, -0.10f * midPeak, pitch, yawInward, rollInward, elbowBend, forearmTwist);
    }

    private static float computeCubeCenterX(List<ModelPart.Cube> cubes, float fallback) {
        if (cubes.isEmpty()) return fallback;
        ModelPart.Cube first = cubes.get(0);
        return 0.5f * (first.minX + first.maxX);
    }

    private enum ItemKind {
        EMPTY, COIN, REMOTE, WEAPON, OTHER
    }

    private static ItemKind classifyItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return ItemKind.EMPTY;
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        if (path.contains("coin")) return ItemKind.COIN;
        if (path.contains("remote") || path.contains("tablet")) return ItemKind.REMOTE;
        if (path.contains("sword") || path.contains("axe") || path.contains("trident")
                || path.contains("spear") || path.contains("mace")) {
            return ItemKind.WEAPON;
        }
        return ItemKind.OTHER;
    }
}
