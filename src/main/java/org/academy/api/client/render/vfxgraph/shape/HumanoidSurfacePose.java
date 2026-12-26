package org.academy.api.client.render.vfxgraph.shape;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import org.academy.internal.client.animation.ArticulatedPartAccess;
import org.academy.internal.client.animation.JointBendField;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/** Per-frame bone transforms for small surface effects and wing sockets, in rendered model local coordinates. */
public final class HumanoidSurfacePose {
    public static final int BODY = 0, HEAD = 1, RIGHT_ARM = 2, LEFT_ARM = 3, RIGHT_LEG = 4, LEFT_LEG = 5;
    private static final Map<Integer, Matrix4f[]> POSES = new HashMap<>();

    private HumanoidSurfacePose() {
    }

    public static void beginFrame() {
        POSES.clear();
    }

    public static Matrix4f @Nullable [] get(int entityId) {
        return POSES.get(entityId);
    }

    public static void capture(int entityId, HumanoidModel<?> model) {
        // Ignore partial armor layer passes where body/head visibility is selectively disabled so
        // armor models never overwrite the avatar's canonical surface pose with stale transforms.
        if (!model.body.visible && !model.head.visible) {
            return;
        }
        var parts = new ModelPart[]{model.body, model.head, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
        var matrices = new Matrix4f[parts.length];
        for (int i = 0; i < parts.length; i++) {
            var pose = new PoseStack();
            model.root().translateAndRotate(pose);
            parts[i].translateAndRotate(pose);
            if (i == BODY && (Object) parts[i] instanceof ArticulatedPartAccess access) {
                JointBendField spine = access.academy$getBendField();
                if (spine != null && spine.isActive() && spine.mode() == JointBendField.Mode.SPINE) {
                    // Align wing socket and upper-chest overlays with the curved upper-chest frame (y = 2 px)!
                    Vector3f chestPos = new Vector3f();
                    Quaternionf chestRot = new Quaternionf();
                    spine.evaluateSpineAttachment(0.0f, 2.0f, 0.0f, chestPos, chestRot);
                    pose.translate(chestPos.x / 16.0f, chestPos.y / 16.0f, chestPos.z / 16.0f);
                    pose.mulPose(chestRot);
                    pose.translate(0.0f, -2.0f / 16.0f, 0.0f);
                }
            }
            matrices[i] = new Matrix4f(pose.last().pose());
        }
        POSES.put(entityId, matrices);
    }
}
