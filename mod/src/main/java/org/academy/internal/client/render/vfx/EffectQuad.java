package org.academy.internal.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import org.academy.api.client.render.Render;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.List;

record EffectQuad(Vector3f a, Vector3f b, Vector3f c, Vector3f d, Vector4f color) {
    static RenderType textured(String name, Identifier texture) {
        return RenderType.create(name, RenderSetup.nonOitBuilder(Render.RenderPipelines.LEVEL_POS_TEX_COLOR_NO_DEPTH_WRITE)
                .withTexture("Sampler0", texture).sortOnUpload().createRenderSetup());
    }

    static void submit(PoseStack poses, SubmitNodeCollector output, Vector3f camera, RenderType type,
                       float inset, List<EffectQuad> quads) {
        if (quads.isEmpty()) return;
        output.submitCustomGeometry(poses, type, (pose, vertices) -> {
            for (var quad : quads) {
                quad.vertex(pose, vertices, camera, quad.a, inset, 1 - inset);
                quad.vertex(pose, vertices, camera, quad.b, 1 - inset, 1 - inset);
                quad.vertex(pose, vertices, camera, quad.c, 1 - inset, inset);
                quad.vertex(pose, vertices, camera, quad.d, inset, inset);
            }
        });
    }

    private void vertex(PoseStack.Pose pose, VertexConsumer vertices, Vector3f camera, Vector3f point, float u, float v) {
        vertices.addVertex(pose.pose(), point.x - camera.x, point.y - camera.y, point.z - camera.z)
                .setUv(u, v).setColor(color.x, color.y, color.z, color.w);
    }
}
