package org.academy.internal.client.renderer.blockentity;

import org.academy.api.client.render.Render;
import org.academy.internal.client.render.overlay.WorldLineOverlayPass;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.world.level.block.ImaginaryDistrictPhase;
import org.academy.internal.common.world.level.block.entity.InertAimDiffusionFieldBlockEntity;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

final class InertAimDiffusionFieldRenderer
        implements BlockEntityRenderer<InertAimDiffusionFieldBlockEntity, InertAimDiffusionFieldRenderer.State> {
    private static final float[] X = {0.0F, 0.303F, -0.303F};
    private static final float[] Z = {-0.35F, 0.175F, 0.175F};
    private static final float BOTTOM = -0.39F;
    private static final float TOP = 0.39F;
    private static final int[] SIDES = {0xFFFFAD2A, 0xFFE27816, 0xFFFFCA52};

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(InertAimDiffusionFieldBlockEntity blockEntity, State state,
                                   float partialTick, Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay overlay) {
        BlockEntityRenderer.super.extractRenderState(blockEntity, state, partialTick, camera, overlay);
        var level = blockEntity.getLevel();
        state.visible = level != null && ImaginaryDistrictPhase.canPerceive(Minecraft.getInstance().player);
        if (level != null) state.age = level.getGameTime() % 240 + partialTick;
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (!state.visible) return;
        pose.pushPose();
        pose.translate(0.5, 0.53 + Math.sin(state.age * Math.PI / 40) * 0.035, 0.5);
        pose.rotate(Axis.YP.rotationDegrees(state.age * 1.5F));
        WorldLineOverlayPass.blockEffects(collector).submitCustomGeometry(pose, Render.RenderTypes.POS_COLOR_QUADS_NO_DEPTH_WRITE, (transform, vertices) -> {
            Matrix4f matrix = transform.pose();
            for (int side = 0; side < 3; side++) {
                int next = (side + 1) % 3;
                vertex(vertices, matrix, side, BOTTOM, SIDES[side]);
                vertex(vertices, matrix, next, BOTTOM, SIDES[side]);
                vertex(vertices, matrix, next, TOP, SIDES[side]);
                vertex(vertices, matrix, side, TOP, SIDES[side]);
            }
            cap(vertices, matrix, TOP, 0xFFFFE184, 1, 2);
            cap(vertices, matrix, BOTTOM, 0xFFDA761C, 2, 1);
        });
        pose.popPose();
    }

    private static void cap(VertexConsumer vertices, Matrix4f matrix, float y, int color, int second, int third) {
        vertex(vertices, matrix, 0, y, color);
        vertex(vertices, matrix, second, y, color);
        vertex(vertices, matrix, third, y, color);
        vertex(vertices, matrix, third, y, color);
    }

    private static void vertex(VertexConsumer vertices, Matrix4f matrix, int corner, float y, int color) {
        vertices.addVertex(matrix, X[corner], y, Z[corner]).setColor(color);
    }

    static final class State extends BlockEntityRenderState {
        private boolean visible;
        private float age;
    }
}
