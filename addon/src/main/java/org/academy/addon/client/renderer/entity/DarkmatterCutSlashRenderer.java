package org.academy.addon.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.academy.addon.client.AddonResources;
import org.academy.addon.client.renderer.entity.state.DarkmatterCutSlashRenderState;
import org.academy.addon.common.world.entity.skill.DarkmatterCutSlash;
import org.joml.Matrix4f;

public final class DarkmatterCutSlashRenderer
        extends EntityRenderer<DarkmatterCutSlash> {
    private final DarkmatterCutSlashRenderState state = new DarkmatterCutSlashRenderState();
    private static final ResourceLocation[] FRAMES = {
            AddonResources.textures.darkmatter_cut_slash_effect_1,
            AddonResources.textures.darkmatter_cut_slash_effect_2,
            AddonResources.textures.darkmatter_cut_slash_effect_3,
            AddonResources.textures.darkmatter_cut_slash_effect_4
    };

    public DarkmatterCutSlashRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    private static void renderSlash(VertexConsumer consumer, Matrix4f matrix, int light,
                                    float alpha, float width, float height, boolean mirrored) {
        var halfWidth = width * 0.5f;
        var halfHeight = height * 0.5f;
        var topV = mirrored ? 1.0f : 0.0f;
        var bottomV = mirrored ? 0.0f : 1.0f;

        addVertex(consumer, matrix, -halfWidth, halfHeight, -halfWidth, 0, topV, alpha, light);
        addVertex(consumer, matrix, halfWidth, halfHeight, -halfWidth, 1, topV, alpha, light);
        addVertex(consumer, matrix, halfWidth, halfHeight, halfWidth, 1, bottomV, alpha, light);
        addVertex(consumer, matrix, -halfWidth, halfHeight, halfWidth, 0, bottomV, alpha, light);

        addVertex(consumer, matrix, -halfWidth, halfHeight, halfWidth, 0, bottomV, alpha, light);
        addVertex(consumer, matrix, halfWidth, halfHeight, halfWidth, 1, bottomV, alpha, light);
        addVertex(consumer, matrix, halfWidth, halfHeight, -halfWidth, 1, topV, alpha, light);
        addVertex(consumer, matrix, -halfWidth, halfHeight, -halfWidth, 0, topV, alpha, light);
    }

    private static void addVertex(VertexConsumer consumer, Matrix4f matrix,
                                  float x, float y, float z, float u, float v,
                                  float alpha, int light) {
        consumer.addVertex(matrix, x, y, z).setColor(1, 1, 1, alpha)
                .setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(0, 1, 0);
    }

    @Override
    public void render(DarkmatterCutSlash entity, float yaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light) {
        state.update(entity, partialTick);
        var swingProgress = Mth.clamp(state.progress * 1.7f, 0.0f, 1.0f);
        var life = Mth.sin(state.progress * Mth.PI);
        var alpha = life * 0.92f;
        if (alpha <= 0.001f) return;
        var frame = Mth.clamp((int) (state.progress * FRAMES.length), 0, FRAMES.length - 1);
        var scale = state.scale * (0.92f + 0.18f * life);
        var width = 5.0f * scale * (0.82f + 0.18f * swingProgress);
        var height = 1.05f * scale;
        var mirrored = state.direction < 0;

        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(270 - state.yRot));
        poseStack.mulPose(Axis.XP.rotationDegrees(-state.xRot));
        var consumer = buffers.getBuffer(RenderType.entityTranslucent(FRAMES[frame]));
        var pose = poseStack.last().pose();
        renderSlash(consumer, pose, light, alpha, width, height, mirrored);
        renderSlash(consumer, pose, light, alpha * 0.52f, width * 0.76f, height * 0.76f, !mirrored);
        poseStack.popPose();
    }

    @Override
    public ResourceLocation getTextureLocation(DarkmatterCutSlash entity) {
        return FRAMES[Mth.clamp(entity.tickCount * FRAMES.length / entity.getDuration(), 0, FRAMES.length - 1)];
    }

    @Override
    public boolean shouldRender(DarkmatterCutSlash entity, Frustum frustum, double x, double y, double z) {
        return entity.shouldRender(x, y, z);
    }
}
