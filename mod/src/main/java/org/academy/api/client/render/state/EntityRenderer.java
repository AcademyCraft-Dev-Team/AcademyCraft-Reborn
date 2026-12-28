package org.academy.api.client.render.state;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

public abstract class EntityRenderer<T extends Entity, S extends EntityRenderState>
        extends net.minecraft.client.renderer.entity.EntityRenderer<T> {
    protected EntityRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    public abstract S createRenderState();

    protected boolean affectedByCulling(T entity) {
        return true;
    }

    @Override
    public boolean shouldRender(T entity, Frustum frustum, double x, double y, double z) {
        return affectedByCulling(entity) ? super.shouldRender(entity, frustum, x, y, z) : entity.shouldRender(x, y, z);
    }

    public void extractRenderState(T entity, S state, float tick) {
        state.extract(entity, tick);
    }

    public void submit(S state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.entity != null && state.entity.getType() == state.entityType) {
            @SuppressWarnings("unchecked")
            T entity = (T) state.entity;
            super.render(entity, state.yRot, state.partialTick, pose, collector.buffers(), state.lightCoords);
        }
    }

    @Override
    public void render(T entity, float yaw, float tick, PoseStack pose, MultiBufferSource buffers, int light) {
        var state = createRenderState();
        extractRenderState(entity, state, tick);
        state.lightCoords = light;
        pose.pushPose();
        try {
            pose.translate(
                    state.x - Mth.lerp(tick, entity.xOld, entity.getX()),
                    state.y - Mth.lerp(tick, entity.yOld, entity.getY()),
                    state.z - Mth.lerp(tick, entity.zOld, entity.getZ()));
            submit(state, pose, new SubmitNodeCollector(buffers), CameraRenderState.current());
        } finally {
            pose.popPose();
        }
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
