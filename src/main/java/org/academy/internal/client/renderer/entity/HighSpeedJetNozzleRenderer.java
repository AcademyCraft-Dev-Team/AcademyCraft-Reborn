package org.academy.internal.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;
import org.academy.api.client.render.Render;
import org.academy.api.client.util.VertexUtil;
import org.academy.internal.client.renderer.entity.state.HighSpeedJetNozzleRenderState;
import org.academy.internal.common.world.entity.skill.HighSpeedJetNozzle;

/** A small white marker whose bright front faces the exhaust. */
public final class HighSpeedJetNozzleRenderer
        extends EntityRenderer<HighSpeedJetNozzle, HighSpeedJetNozzleRenderState> {
    private static final float[][][] CUBE = VertexUtil.Box.getBoxVertices(
            new AABB(-0.5, -0.5, -0.5, 0.5, 0.5, 0.5));
    private static final int[] COLORS = {
            0xFFFFFFFF, 0xFFDDDDDD, 0xFFF8F8F8, 0xFFCCCCCC, 0xFFEAEAEA, 0xFFEAEAEA
    };

    public HighSpeedJetNozzleRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void submit(
            HighSpeedJetNozzleRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector nodeCollector,
            CameraRenderState cameraRenderState
    ) {
        poseStack.pushPose();
        poseStack.mulPose(Axis.YN.rotationDegrees(state.yRot));
        poseStack.mulPose(Axis.XP.rotationDegrees(state.xRot));
        float size = state.active ? 0.16f : 0.125f;
        poseStack.translate(0, 0, size * 0.25f);
        poseStack.scale(size, size, size);
        nodeCollector.submitCustomGeometry(poseStack, Render.RenderTypes.POS_COLOR_QUADS, (pose, vertices) -> {
            for (int face = 0; face < CUBE.length; face++) {
                for (var point : CUBE[face]) {
                    vertices.addVertex(pose.pose(), point[0], point[1], point[2]).setColor(COLORS[face]);
                }
            }
        });
        poseStack.popPose();
    }

    @Override
    public HighSpeedJetNozzleRenderState createRenderState() {
        return new HighSpeedJetNozzleRenderState();
    }

    @Override
    public void extractRenderState(
            HighSpeedJetNozzle entity,
            HighSpeedJetNozzleRenderState state,
            float partialTick
    ) {
        super.extractRenderState(entity, state, partialTick);
        state.xRot = entity.getXRot();
        state.yRot = entity.getYRot();
        state.active = entity.activeTicks() > 0;
    }
}
