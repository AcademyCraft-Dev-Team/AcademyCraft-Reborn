package org.academy.api.client.render.state;

import net.minecraft.client.renderer.texture.OverlayTexture;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jspecify.annotations.Nullable;

public class SubmitNodeCollector {
    private final MultiBufferSource buffers;

    public SubmitNodeCollector(MultiBufferSource buffers) {
        this.buffers = buffers;
    }

    public MultiBufferSource buffers() {
        return buffers;
    }

    public SubmitNodeCollector order(int order) {
        return this;
    }

    @FunctionalInterface
    public interface CustomGeometryRenderer {
        void render(PoseStack.Pose transform, VertexConsumer vertices);
    }

    public void submitCustomGeometry(PoseStack pose, RenderType type, CustomGeometryRenderer renderer) {
        renderer.render(pose.last().copy(), buffers.getBuffer(type));
    }

    public <S> void submitModel(Model<S> model, S state, PoseStack pose, RenderType type, int light, int overlay, int outline) {
        model.setupAnim(state);
        model.renderToBuffer(pose, buffers.getBuffer(type), light, overlay);
    }

    public <S> void submitModel(Model<S> model, S state, PoseStack pose, ResourceLocation texture, int light, int overlay, int outline) {
        submitModel(model, state, pose, model.renderType(texture), light, overlay, outline);
    }

    public void submitMovingBlock(PoseStack pose, MovingBlockRenderState state, int outline) {
        var dispatcher = Minecraft.getInstance().getBlockRenderer();
        var block = state.blockState;
        var model = dispatcher.getBlockModel(block);
        var data = model.getModelData(state, state.blockPos, block, ModelData.EMPTY);
        long seed = block.getSeed(state.randomSeedPos);
        var random = RandomSource.create(seed);
        for (var layer : model.getRenderTypes(block, random, data)) {
            pose.pushPose();
            dispatcher.getModelRenderer().tesselateBlock(state, model, block, state.blockPos, pose,
                    buffers.getBuffer(RenderTypeHelper.getMovingBlockRenderType(layer)), true, random, seed,
                    OverlayTexture.NO_OVERLAY, data, layer);
            pose.popPose();
        }
    }

    public void submitModelPart(ModelPart model, PoseStack pose, RenderType type, int light, int overlay, @Nullable TextureAtlasSprite sprite) {
        var consumer = buffers.getBuffer(type);
        model.render(pose, sprite == null ? consumer : sprite.wrap(consumer), light, overlay);
    }
}
