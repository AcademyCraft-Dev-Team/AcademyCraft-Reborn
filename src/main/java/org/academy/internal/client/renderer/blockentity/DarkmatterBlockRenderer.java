package org.academy.internal.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.RandomSource;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.internal.common.world.level.block.entity.DarkmatterBlockEntity;
import org.jspecify.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

final class DarkmatterBlockRenderer implements BlockEntityRenderer<DarkmatterBlockEntity, DarkmatterBlockRenderer.State> {
    private static final RenderType SHIMMER = RenderType.create("academy_darkmatter_shimmer",
            RenderSetup.builder(RenderPipelines.GLINT).withTexture("Sampler0", ItemFeatureRenderer.ENCHANTED_GLINT_ITEM)
                    .setTextureTransform(new TextureTransform("academy_darkmatter_shimmer", () -> {
                        float phase = (System.nanoTime() / 1_000_000L % 32_000L) / 32_000.0f;
                        return new Matrix4f().translation(-phase, phase * 2, 0).rotateZ(0.25f).scale(0.8f);
                    })).createRenderSetup());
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
        state.shimmer = List.of();
        if (!block.getBlockState().getValue(DarkmatterConfigurableBlock.CUSTOM_APPEARANCE)) return;
        var behavior = block.profile().behavior();
        var observer = Minecraft.getInstance().player;
        if (observer == null || !behavior.visibility().permits(observer.getUUID())) return;
        var template = behavior.template().flatMap(BuiltInRegistries.BLOCK::getOptional).map(Block::defaultBlockState);
        var appearance = template.orElseGet(() -> block.getBlockState()
                .setValue(DarkmatterConfigurableBlock.CUSTOM_APPEARANCE, false));
        models.update(state.model, appearance, context);
        if (template.isPresent()) {
            var parts = new ArrayList<BlockStateModelPart>();
            Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(appearance)
                    .collectParts(BlockAndTintGetter.EMPTY, net.minecraft.core.BlockPos.ZERO, appearance,
                            RandomSource.create(42L), parts);
            state.shimmer = List.copyOf(parts);
        }
    }

    @Override
    public void submit(State state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.model.isEmpty()) return;
        state.model.submitMultiLayer(poses, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
        if (!state.shimmer.isEmpty()) {
            collector.order(1).submitBlockModel(poses, SHIMMER, state.shimmer, BlockModelRenderState.EMPTY_TINTS,
                    state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
        }
    }

    static final class State extends BlockEntityRenderState {
        private final BlockModelRenderState model = new BlockModelRenderState();
        private List<BlockStateModelPart> shimmer = List.of();
    }
}
