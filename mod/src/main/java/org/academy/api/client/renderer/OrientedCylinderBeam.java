package org.academy.api.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import org.academy.api.client.render.state.SubmitNodeCollector;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.util.VertexUtil;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

public final class OrientedCylinderBeam {
    private static final float[][] CYLINDER = VertexUtil.Cylinder.getCylinderVertexBuffer(0, 1, 0.5f, 12, true);

    private OrientedCylinderBeam() {
    }

    public static boolean preparePose(PoseStack poseStack, Vec3 start, @Nullable Vec3 direction, float length) {
        if (direction == null) return false;
        var directionLengthSqr = direction.lengthSqr();
        if (!(length > 0.0f)
                || !Float.isFinite(length)
                || !Double.isFinite(directionLengthSqr)
                || directionLengthSqr <= 1.0e-12) {
            return false;
        }
        var normalized = direction.normalize();
        poseStack.pushPose();
        poseStack.translate(start.x, start.y, start.z);
        poseStack.mulPose(new Quaternionf().rotationTo(
                new Vector3f(0.0f, 1.0f, 0.0f),
                new Vector3f((float) normalized.x, (float) normalized.y, (float) normalized.z)
        ));
        return true;
    }

    public static void submitLayer(
            SubmitNodeCollector nodeCollector,
            PoseStack poseStack,
            float length,
            float radius,
            RenderType renderType,
            float red,
            float green,
            float blue,
            float alpha
    ) {
        poseStack.pushPose();
        poseStack.scale(radius, length, radius);
        nodeCollector.submitCustomGeometry(
                poseStack,
                renderType,
                (pose, consumer) -> CylinderRenderer.renderCylinder(
                        pose, consumer, CYLINDER, red, green, blue, alpha, 0xF000F0, 0
                )
        );
        poseStack.popPose();
    }
}
