package org.academy.api.client.render.state;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

public interface BlockEntityRenderer<T extends BlockEntity, S extends BlockEntityRenderState>
        extends net.minecraft.client.renderer.blockentity.BlockEntityRenderer<T> {
    S createRenderState();

    default void extractRenderState(T entity, S state, float tick, Vec3 camera,
                                    BlockEntityRenderState.@Nullable CrumblingOverlay overlay) {
        state.blockPos = entity.getBlockPos();
        state.blockState = entity.getBlockState();
        state.breakProgress = overlay;
    }

    void submit(S state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera);

    @Override
    default void render(T entity, float tick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var state = createRenderState();
        var camera = CameraRenderState.current();
        extractRenderState(entity, state, tick, camera.pos, null);
        state.lightCoords = light;
        state.overlayCoords = overlay;
        submit(state, pose, new SubmitNodeCollector(buffers), camera);
    }
}
