package org.academy.internal.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.internal.common.world.level.block.entity.DarkmatterBlockEntity;
import org.jspecify.annotations.Nullable;

final class DarkmatterBlockRenderer implements BlockEntityRenderer<DarkmatterBlockEntity, DarkmatterBlockRenderer.State> {
    private final BlockModelResolver models;
    private final BlockDisplayContext context = BlockDisplayContext.create();

    DarkmatterBlockRenderer(BlockEntityRendererProvider.Context context) {
        models = context.blockModelResolver();
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(DarkmatterBlockEntity block, State state, float partialTick,
                                   Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay crumbling) {
        BlockEntityRenderer.super.extractRenderState(block, state, partialTick, camera, crumbling);
        state.model.clear();
        if (!block.getBlockState().getValue(DarkmatterConfigurableBlock.CUSTOM_APPEARANCE)) return;
        var behavior = block.profile().behavior();
        var observer = Minecraft.getInstance().player;
        if (observer == null || !behavior.visibility().permits(observer.getUUID())) return;
        var appearance = behavior.template().flatMap(BuiltInRegistries.BLOCK::getOptional)
                .map(Block::defaultBlockState).orElseGet(() -> block.getBlockState()
                        .setValue(DarkmatterConfigurableBlock.CUSTOM_APPEARANCE, false));
        models.update(state.model, appearance, context);
    }

    @Override
    public void submit(State state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.model.isEmpty()) return;
        poses.pushPose();
        poses.translate(.5, .5, .5);
        state.model.submitMultiLayer(poses, collector, state.lightCoords, 0, 0);
        poses.popPose();
    }

    static final class State extends BlockEntityRenderState {
        private final BlockModelRenderState model = new BlockModelRenderState();
    }
}
