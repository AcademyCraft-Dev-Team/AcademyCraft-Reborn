package org.academy.internal.client.animation;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.ClientHooks;
import org.academy.api.client.animation.MotionCurves;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.common.ability.SkillCastPoseId;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.List;

public final class FirstPersonCastRenderer {

    public static final float BASE_SHOULDER_X = 0.58f;
    public static final float BASE_SHOULDER_Y = -0.60f;
    public static final float BASE_SHOULDER_Z = -0.08f;

    public static final float ITEM_PIVOT_X = 0.56f;
    public static final float ITEM_PIVOT_Y = -0.60f;
    public static final float ITEM_PIVOT_Z = -0.16f;

    private static final float PALM_Y = JointBendField.ARM_MAX_Y - 1.0f;
    private static final float PALM_SCREEN_LIMIT = 0.88f;
    private static final float MIN_PALM_DEPTH = 0.34f;
    private static final float D2R = Mth.DEG_TO_RAD;

    private FirstPersonCastRenderer() {
    }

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

    public record SolvedFirstPersonArm(
            Matrix4f armMatrix,
            float elbowBendDeg,
            float forearmTwistDeg
    ) {
    }

    public record EvaluatedJoints(Vector3f shoulder, Vector3f elbow, Vector3f wrist) {

        public Vector2f projectedWrist() {
            float depth = Math.max(0.05f, -wrist.z);
            return new Vector2f(wrist.x / depth, wrist.y / depth);
        }
    }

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
            TemporalAvatarPose.FirstPersonSnapshot snap
    ) {
        if (!itemStack.isEmpty() || snap.weight() <= 0.005f) {
            return false;
        }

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

        float equipOffset = inverseArmHeight * (hand == InteractionHand.OFF_HAND ? -0.35f : -0.45f);

        SolvedFirstPersonArm solved = solveFirstPersonArm(
                snap.pose(), isPrimaryHand, snap.normalizedProgress(), snap.elapsedSeconds(),
                snap.chargeProgress(), snap.rollRadians(),
                snap.forwardX(), snap.forwardY(), snap.forwardZ(),
                side, snap.weight(), equipOffset
        );

        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return false;
        PlayerModel<?> model = renderer.getModel();
        ModelPart armPart = isRight ? model.rightArm : model.leftArm;
        ModelPart sleevePart = isRight ? model.rightSleeve : model.leftSleeve;
        boolean showSleeve = player.isModelPartShown(isRight ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
        var skin = player.getSkin().texture();

        List<ModelPart.Cube> armCubes = armPart.cubes;
        if (armCubes.isEmpty()) return false;
        List<ModelPart.Cube> sleeveCubes = showSleeve
                ? sleevePart.cubes
                : List.of();
        var armCube = armCubes.getFirst();
        float armCenterX = 0.5f * (armCube.minX + armCube.maxX);
        JointBendField bendField = JointBendField.arm(
                solved.elbowBendDeg() * D2R,
                solved.forearmTwistDeg() * side * D2R
        );

        var handView = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(poseStack.last().pose());
        keepPalmInView(solved.armMatrix(), bendField, handView, RenderSystem.getProjectionMatrix());

        poseStack.pushPose();
        try {
            if (hand == InteractionHand.OFF_HAND) {
                poseStack.translate(0.0f, (1.0f - snap.weight()) * -0.78f, 0.0f);
            }
            poseStack.mulPose(solved.armMatrix());
            poseStack.translate(-armCenterX / 16.0f, 0.0f, 0.0f);

            poseStack.pushPose();
            try {
                poseStack.translate(side * 5.0f / 16.0f, -2.0f / 16.0f, 0.0f);
                boolean handled = ClientHooks.renderSpecificFirstPersonArm(poseStack, collector.buffers(), packedLight, player, arm);
                YsmAnimationClient.recordPlayerModel(player, handled);
                if (handled) return true;
            } finally {
                poseStack.popPose();
            }

            var renderType = RenderType.entityTranslucent(skin);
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

    static void keepPalmInView(Matrix4f arm, JointBendField bend, Matrix4fc handView, Matrix4fc projection) {
        var palm = bend.deformPoint(0, PALM_Y, 0, 0, 0, new Vector3f()).mul(1.0f / 16.0f);
        arm.transformPosition(palm);
        handView.transformPosition(palm);

        float depth = Math.max(-palm.z, MIN_PALM_DEPTH);
        float slopeX = PALM_SCREEN_LIMIT / projection.m00();
        float slopeY = PALM_SCREEN_LIMIT / projection.m11();
        float dx = correctionAtEdge(palm.x, depth, slopeX);
        depth += Math.abs(dx) * slopeX;
        float dy = correctionAtEdge(palm.y, depth, slopeY);
        depth += Math.abs(dy) * slopeY;
        if (dx == 0 && dy == 0 && depth == -palm.z) return;

        var shift = new Vector3f(dx, dy, -depth - palm.z);
        handView.invertAffine(new Matrix4f()).transformDirection(shift);
        arm.translateLocal(shift);
    }

    private static float correctionAtEdge(float position, float depth, float slope) {
        float limit = depth * slope;
        return (Mth.clamp(position, -limit, limit) - position) / (1.0f + slope * slope);
    }

    public static boolean applyHeldItemTransform(
            AbstractClientPlayer player,
            InteractionHand hand,
            ItemStack itemStack,
            ItemStack mainHandStack,
            ItemStack offHandStack,
            PoseStack poseStack,
            TemporalAvatarPose.FirstPersonSnapshot snap
    ) {
        if (itemStack.isEmpty() || snap.weight() <= 0.005f) return false;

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

    public static boolean isTwoHandedMapState(@Nullable ItemStack mainHand, @Nullable ItemStack offHand) {
        return mainHand != null && mainHand.is(Items.FILLED_MAP) && (offHand == null || offHand.isEmpty());
    }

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

        Vector3f shoulder = new Vector3f(
                side * 0.50f,
                -0.50f + extraY,
                -0.02f
        );

        float travel = 2.0f * phase - 1.0f;
        float radiusX = heavy ? 0.145f : 0.14f;
        float radiusY = heavy ? 0.125f : 0.12f;
        Vector3f slashWrist = new Vector3f(
                side * 0.28f + sweep.x * travel * radiusX,
                -0.26f + sweep.y * travel * radiusY + extraY * 0.6f,
                -0.46f - 0.008f * midPeak
        );

        Vector3f restWrist = new Vector3f(side * 0.40f, -0.44f + extraY, -0.46f);
        float w = Mth.clamp(weight, 0.0f, 1.0f);
        Vector3f targetWrist = new Vector3f(restWrist).lerp(slashWrist, w);

        float twistDeg = Mth.clamp(sweep.y * 36.0f * side * w, -42.0f, 42.0f);
        return solveTwoBoneCameraArm(shoulder, targetWrist, side, twistDeg);
    }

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

        Vector3f pole = new Vector3f(side * 0.86f, -0.52f, 0.12f).normalize();
        Vector3f eDir = new Vector3f(pole).fma(-pole.dot(dir), dir);
        if (eDir.lengthSquared() < 1.0e-5f) {
            eDir.set(side, 0.0f, 0.0f);
            eDir.fma(-eDir.dot(dir), dir);
        }
        eDir.normalize();

        float loRad = 10.0f * D2R;
        float hiRad = 118.0f * D2R;
        Vector3f localWrist = new Vector3f();
        float maxReach = sampleLocalWristReach(loRad, localWrist);
        float minReach = sampleLocalWristReach(hiRad, localWrist);
        float targetDist = Mth.clamp(rawDist, minReach, maxReach);

        for (int iter = 0; iter < 10; iter++) {
            float mid = 0.5f * (loRad + hiRad);
            float midReach = sampleLocalWristReach(mid, localWrist);

            if (midReach > targetDist) {
                loRad = mid;
            } else {
                hiRad = mid;
            }
        }
        float solvedBendRad = 0.5f * (loRad + hiRad);
        float actualReach = sampleLocalWristReach(solvedBendRad, localWrist);

        float cosBeta = Mth.clamp(localWrist.y / Math.max(1.0e-5f, actualReach), -1.0f, 1.0f);
        float sinBeta = Mth.clamp(-localWrist.z / Math.max(1.0e-5f, actualReach), 0.0f, 1.0f);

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

    public static Matrix4f buildFirstPersonArmMatrix(ArmPose pose, float side, float extraY) {
        float sx = side * (BASE_SHOULDER_X + Mth.clamp(pose.shoulderOffsetX(), -0.06f, 0.12f));
        float sy = BASE_SHOULDER_Y + Mth.clamp(pose.shoulderOffsetY(), -0.16f, 0.16f) + extraY;
        float sz = BASE_SHOULDER_Z + Mth.clamp(pose.shoulderOffsetZ(), -0.18f, 0.14f);

        Matrix4f m = new Matrix4f().translation(sx, sy, sz);
        m.rotateY(side * pose.yawInwardDeg() * D2R);
        m.rotateX(pose.pitchDeg() * D2R);
        m.rotateZ(side * pose.rollInwardDeg() * D2R);

        m.rotateZ(Mth.PI);
        m.rotateX(-Mth.HALF_PI);
        return m;
    }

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

            case MATTER_WEAVE -> {
                float alt = MotionCurves.breathWave(t, 0.75f);
                float sign = primary ? 1.0f : -1.0f;
                yield new ArmPose(
                        0.01f, 0.04f + alt * 0.025f * sign, -0.09f,
                        16.0f + alt * 6.0f * sign,
                        22.0f, 52.0f, 56.0f - alt * 10.0f * sign, -16.0f * sign
                );
            }
            case SLASH_SWEEP ->
                    evaluatePlaneSyncedItemSlash(rollRadians, forwardX, forwardY, forwardZ, u, side, false);
            case WINGS_SPREAD -> {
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

    private enum ItemKind {
        EMPTY, COIN, REMOTE, WEAPON, OTHER
    }

    private static ItemKind classifyItem(@Nullable ItemStack stack) {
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
