package org.academy.internal.client.animation;

import com.geckolib.animation.state.BoneSnapshot;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;

/**
 * Maps the supplied Gecko player skeleton's root pivot onto the vanilla player model.
 */
public final class GeckoPlayerModelAdapter {
    /**
     * Gecko's {@code all} bone is at the feet, which maps to vanilla model Y=24.
     */
    static final float ROOT_PIVOT_Y = 24.0f;

    private GeckoPlayerModelAdapter() {
    }

    /**
     * Flatten the authored all/torso/body/legs hierarchy onto vanilla's flat limb
     * hierarchy. Keep each target model's rest pivots, including slim arms/armor.
     */
    public static void apply(HumanoidModel<?> model, Map<String, BoneSnapshot> snapshots) {
        var root = snapshots.get("all");
        if (root != null) applyTransform(model.root(), deformation(root, pivot(root)));
        applyPart(model.head, snapshots.get("head"), snapshots);
        applyPart(model.body, snapshots.get("body"), snapshots);
        applyPart(model.rightArm, snapshots.get("rightArm"), snapshots);
        applyPart(model.leftArm, snapshots.get("leftArm"), snapshots);
        applyPart(model.rightLeg, snapshots.get("ringhtLeg"), snapshots);
        applyPart(model.leftLeg, snapshots.get("leftLeg"), snapshots);
    }

    private static void applyPart(ModelPart part, BoneSnapshot snapshot, Map<String, BoneSnapshot> snapshots) {
        if (snapshot == null) return;
        var transform = ancestors(snapshot, snapshots);
        transform.mul(deformation(snapshot, new Vector3f(part.x, part.y, part.z)));
        applyTransform(part, transform);
    }

    private static Matrix4f ancestors(BoneSnapshot snapshot, Map<String, BoneSnapshot> snapshots) {
        var parent = snapshot.getBone().parent();
        // The root's deformation is applied once by ModelPart.root, also for armor.
        if (parent == null || parent.name().equals("all")) return new Matrix4f();
        var parentSnapshot = snapshots.get(parent.name());
        if (parentSnapshot == null) return new Matrix4f();
        return ancestors(parentSnapshot, snapshots).mul(deformation(parentSnapshot, pivot(parentSnapshot)));
    }

    static Vector3f pivot(BoneSnapshot snapshot) {
        var bone = snapshot.getBone();
        return new Vector3f(bone.pivotX(), ROOT_PIVOT_Y - bone.pivotY(), bone.pivotZ());
    }

    static Matrix4f deformation(BoneSnapshot snapshot, Vector3f pivot) {
        var bone = snapshot.getBone();
        return new Matrix4f()
                .translation(snapshot.getTranslateX(), -snapshot.getTranslateY(), snapshot.getTranslateZ())
                .translate(pivot)
                .rotateZYX(bone.baseRotZ() + snapshot.getRotZ(),
                        bone.baseRotY() + snapshot.getRotY(), bone.baseRotX() + snapshot.getRotX())
                .scale(snapshot.getScaleX(), snapshot.getScaleY(), snapshot.getScaleZ())
                .translate(-pivot.x, -pivot.y, -pivot.z);
    }

    private static void applyTransform(ModelPart part, Matrix4f transform) {
        var position = transform.transformPosition(new Vector3f(part.x, part.y, part.z));
        var rotation = transform.getUnnormalizedRotation(new Quaternionf()).getEulerAnglesZYX(new Vector3f());
        var scale = transform.getScale(new Vector3f());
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
