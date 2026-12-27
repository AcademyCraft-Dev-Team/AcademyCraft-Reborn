package org.academy.internal.client.animation;

import software.bernie.geckolib.animation.state.BoneSnapshot;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.Map;

public final class GeckoPlayerModelAdapter {
    static final float ROOT_PIVOT_Y = 24.0f;

    private GeckoPlayerModelAdapter() {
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
