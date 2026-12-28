package org.academy.internal.client.animation;

import com.mojang.blaze3d.vertex.PoseStack;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

public interface ArticulatedPartAccess extends HumanoidSurfacePose.ChestAttachment {
    @Nullable JointBendField academy$getBendField();

    void academy$setBendField(@Nullable JointBendField field);

    @Override
    default void academy$applyChestBend(PoseStack pose) {
        var spine = academy$getBendField();
        if (spine == null || !spine.isActive() || spine.mode() != JointBendField.Mode.SPINE) return;
        var position = new Vector3f();
        var rotation = new Quaternionf();
        spine.evaluateSpineAttachment(0, 2, 0, position, rotation);
        pose.translate(position.x / 16, position.y / 16, position.z / 16);
        pose.mulPose(rotation);
        pose.translate(0, -2.0f / 16, 0);
    }
}
