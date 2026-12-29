package org.academy.addon.client.renderer.blockentity;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.RegisterRenderBuffersEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.academy.addon.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.addon.common.world.level.block.entity.DarkmatterBlockEntity;
import org.joml.Matrix4f;

public final class DarkmatterBlockRenderer implements BlockEntityRenderer<DarkmatterBlockEntity> {
    static final RenderType SHIMMER = RenderType.create("academy_darkmatter_shimmer",
            DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.QUADS, 1536,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_GLINT_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(ItemRenderer.ENCHANTED_GLINT_ITEM, true, false))
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setDepthTestState(RenderStateShard.EQUAL_DEPTH_TEST)
                    .setTransparencyState(RenderStateShard.GLINT_TRANSPARENCY)
                    .setTexturingState(new RenderStateShard.TexturingStateShard("academy_darkmatter_shimmer", () -> {
                        long elapsedMillis = System.nanoTime() / 1_000_000L;
                        float phase = (elapsedMillis % 32_000L) / 32_000.0f;
                        RenderSystem.setTextureMatrix(new Matrix4f().translation(-phase, phase * 2, 0).rotateZ(0.25f).scale(0.8f));
                    }, RenderSystem::resetTextureMatrix))
                    .createCompositeState(false));
    private static final Direction[] DIRECTIONS = Direction.values();
    private final BlockRenderDispatcher models;

    public DarkmatterBlockRenderer(BlockEntityRendererProvider.Context context) {
        models = context.getBlockRenderDispatcher();
    }

    public static void registerBuffers(RegisterRenderBuffersEvent event) {
        event.registerRenderBuffer(SHIMMER);
    }

    @Override
    public void render(DarkmatterBlockEntity block, float partialTick, PoseStack poses, MultiBufferSource buffers,
                       int light, int overlay) {
        if (!block.getBlockState().getValue(DarkmatterConfigurableBlock.CUSTOM_APPEARANCE)) return;
        var behavior = block.profile().behavior();
        var observer = Minecraft.getInstance().player;
        if (observer == null || !behavior.visibility().permits(observer.getUUID())) return;
        var template = behavior.template().flatMap(DarkmatterConfigurableBlock::resolveTemplate);
        var appearance = template.orElseGet(() -> block.getBlockState()
                .setValue(DarkmatterConfigurableBlock.CUSTOM_APPEARANCE, false));
        models.renderSingleBlock(appearance, poses, buffers, light, overlay, ModelData.EMPTY, null);
        if (behavior.glint()) renderShimmer(models, poses, buffers, appearance, 42L);
    }

    static boolean renderShimmer(BlockRenderDispatcher models, PoseStack poses, MultiBufferSource buffers,
                                 BlockState state, long seed) {
        if (state.getRenderShape() != RenderShape.MODEL) return false;
        var model = models.getBlockModel(state);
        var random = RandomSource.create(seed);
        var vertices = buffers.getBuffer(SHIMMER);
        boolean rendered = false;
        for (int index = 0; index <= DIRECTIONS.length; index++) {
            var direction = index == DIRECTIONS.length ? null : DIRECTIONS[index];
            random.setSeed(seed);
            for (var quad : model.getQuads(state, direction, random, ModelData.EMPTY, null)) {
                vertices.putBulkData(poses.last(), quad, 1, 1, 1, 1, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
                rendered = true;
            }
        }
        return rendered;
    }
}
