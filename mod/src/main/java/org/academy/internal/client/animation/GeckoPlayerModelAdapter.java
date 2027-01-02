package org.academy.internal.client.animation;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import org.academy.api.client.render.state.AvatarRenderState;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import software.bernie.geckolib.animation.state.BoneSnapshot;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.util.RenderUtil;

import java.util.Map;

public final class GeckoPlayerModelAdapter {
    static final float ROOT_PIVOT_Y = 24.0f;

    private GeckoPlayerModelAdapter() {
    }

    public static boolean applyFlightBone(PoseStack pose, AbstractClientPlayer player, GeoBone bone) {
        var part = switch (bone.getName()) {
            case "root" -> "all";
            case "waist" -> "torso";
            case "body", "head" -> bone.getName();
            case "left_arm" -> "leftArm";
            case "right_arm" -> "rightArm";
            case "left_leg" -> "leftLeg";
            case "right_leg" -> "ringhtLeg";
            default -> null;
        };
        if (part == null || !(EntityRenderContext.current(player) instanceof AvatarRenderState state)) return false;
        var snapshots = WingFlightAnimationClient.modelPose(state, player);
        if (snapshots == null) return false;
        if ((state.isUsingItem || state.swingAnimation > 0) && part.endsWith("Arm")) return false;
        var sample = snapshots.get(part);
        float pitch = 0, yaw = 0, roll = 0;
        if (sample != null) {
            pose.translate(-sample.getOffsetX() / 16, sample.getOffsetY() / 16, sample.getOffsetZ() / 16);
            pitch = -sample.getRotX();
            yaw = -sample.getRotY();
            roll = sample.getRotZ();
        }
        if (part.equals("head")) {
            pitch -= state.xRot * Mth.DEG_TO_RAD;
            yaw -= state.yRot * Mth.DEG_TO_RAD;
        }
        RenderUtil.translateToPivotPoint(pose, bone);
        RenderUtil.optionalRotateZYX(pose, roll, yaw, pitch);
        RenderUtil.scaleMatrixForBone(pose, bone);
        RenderUtil.translateAwayFromPivotPoint(pose, bone);
        return true;
    }

    public static float capePitch(float vanillaPitch, float torsoPitch) {
        float restPitch = 6.0f * Mth.DEG_TO_RAD;
        float forwardLean = Math.max(0.0f, vanillaPitch - restPitch);
        return vanillaPitch - Math.min(forwardLean, Math.max(0.0f, torsoPitch));
    }

    public static Matrix4f backPose(Matrix4f origin, AvatarRenderState state) {
        var pose = origin.rotateY(Mth.PI - state.bodyRot * Mth.DEG_TO_RAD).scale(state.scale);
        if (state.isFallFlying) {
            float ticks = state.fallFlyingTimeInTicks;
            pose.rotateX(Math.min(1.0f, ticks * ticks / 100.0f) * (-90.0f - state.xRot) * Mth.DEG_TO_RAD);
        } else if (state.swimAmount > 0) {
            pose.rotateX(state.swimAmount * (-90.0f - state.xRot) * Mth.DEG_TO_RAD);
            if (state.isVisuallySwimming) pose.translate(0, -1, 0.3f);
        }
        pose.scale(-0.9375f, -0.9375f, 0.9375f).translate(0, -1.501f, 0);
        var snapshots = WingFlightAnimationClient.bonePose(state);
        if (snapshots == null) {
            if (state.isCrouching) pose.translate(0, 3.2f / 16, 0).rotateX(0.5f);
            return pose;
        }
        return applyTorso(pose, snapshots);
    }

    public static Matrix4f applyTorso(Matrix4f pose, Map<String, BoneSnapshot> snapshots) {
        var root = snapshots.get("all");
        var body = snapshots.get("body");
        pose.scale(1f / 16);
        if (root != null) pose.mul(deformation(root, pivot(root)));
        if (body != null) pose.mul(ancestors(body, snapshots)).mul(deformation(body, new Vector3f()));
        return pose.scale(16);
    }

    public static void apply(HumanoidModel<?> model, Map<String, BoneSnapshot> snapshots) {
        applyLocal(model, snapshots);
        applyRoot(model, snapshots);
    }

    public static void applyLocal(HumanoidModel<?> model, Map<String, BoneSnapshot> snapshots) {
        applyPart(model.head, snapshots.get("head"), snapshots);
        applyPart(model.body, snapshots.get("body"), snapshots);
        applyPart(model.rightArm, snapshots.get("rightArm"), snapshots);
        applyPart(model.leftArm, snapshots.get("leftArm"), snapshots);
        applyPart(model.rightLeg, snapshots.get("ringhtLeg"), snapshots);
        applyPart(model.leftLeg, snapshots.get("leftLeg"), snapshots);
    }

    public static void applyRoot(HumanoidModel<?> model, Map<String, BoneSnapshot> snapshots) {
        var root = snapshots.get("all");
        if (root == null) return;
        var transform = deformation(root, pivot(root));
        for (var part : new ModelPart[]{model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg}) {
            var local = new Matrix4f(transform).translate(part.x, part.y, part.z)
                    .rotateZYX(part.zRot, part.yRot, part.xRot)
                    .scale(part.xScale, part.yScale, part.zScale);
            part.setPos(0, 0, 0);
            applyTransform(part, local);
        }
        model.hat.copyFrom(model.head);
    }

    private static void applyPart(ModelPart part, @Nullable BoneSnapshot snapshot, Map<String, BoneSnapshot> snapshots) {
        if (snapshot == null) return;
        var transform = ancestors(snapshot, snapshots);
        transform.mul(deformation(snapshot, new Vector3f(part.x, part.y, part.z)));
        applyTransform(part, transform);
    }

    private static Matrix4f ancestors(BoneSnapshot snapshot, Map<String, BoneSnapshot> snapshots) {
        var parent = snapshot.getBone().getParent();
        if (parent == null || parent.getName().equals("all")) return new Matrix4f();
        var parentSnapshot = snapshots.get(parent.getName());
        if (parentSnapshot == null) return new Matrix4f();
        return ancestors(parentSnapshot, snapshots).mul(deformation(parentSnapshot, pivot(parentSnapshot)));
    }

    static Vector3f pivot(BoneSnapshot snapshot) {
        var bone = snapshot.getBone();
        return new Vector3f(bone.getPivotX(), ROOT_PIVOT_Y - bone.getPivotY(), bone.getPivotZ());
    }

    static Matrix4f deformation(BoneSnapshot snapshot, Vector3f pivot) {
        return new Matrix4f()
                .translation(snapshot.getOffsetX(), -snapshot.getOffsetY(), snapshot.getOffsetZ())
                .translate(pivot)
                .rotateZYX(snapshot.getRotZ(),
                        snapshot.getRotY(), snapshot.getRotX())
                .scale(snapshot.getScaleX(), snapshot.getScaleY(), snapshot.getScaleZ())
                .translate(-pivot.x, -pivot.y, -pivot.z);
    }

    private static void applyTransform(ModelPart part, Matrix4f transform) {
        var position = transform.transformPosition(new Vector3f(part.x, part.y, part.z));
        var scale = transform.getScale(new Vector3f());
        var rotation = transform.normalize3x3().getEulerAnglesZYX(new Vector3f());
        part.x = position.x;
        part.y = position.y;
        part.z = position.z;
        part.xRot = rotation.x;
        part.yRot = rotation.y;
        part.zRot = rotation.z;
        part.xScale = scale.x;
        part.yScale = scale.y;
        part.zScale = scale.z;
    }

    public static void applyRootPivot(ModelPart root) {
        var compensation = rootPivotCompensation(root.xRot, root.yRot, root.zRot);
        root.x += compensation.x;
        root.y += compensation.y;
        root.z += compensation.z;
    }

    static Vector3f rootPivotCompensation(float xRot, float yRot, float zRot) {
        var rotatedPivot = new Vector3f(0.0f, ROOT_PIVOT_Y, 0.0f);
        new Quaternionf().rotationZYX(zRot, yRot, xRot).transform(rotatedPivot);
        return new Vector3f(
                -rotatedPivot.x,
                ROOT_PIVOT_Y - rotatedPivot.y,
                -rotatedPivot.z
        );
    }
}
