package org.academy.internal.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.client.render.state.BlockEntityRenderer;
import org.academy.api.client.render.state.BlockEntityRenderState;
import org.academy.api.client.render.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.resources.R;
import org.academy.internal.client.model.WindGenBaseModel;
import org.academy.internal.client.renderer.blockentity.state.WindGenBaseRenderState;
import org.academy.internal.common.world.level.block.entity.WindGenBaseBlockEntity;
import org.jspecify.annotations.Nullable;

public final class WindGenBaseRenderer implements BlockEntityRenderer<WindGenBaseBlockEntity, WindGenBaseRenderState> {
    public static final WindGenBaseRenderer INSTANCE = new WindGenBaseRenderer();

    private WindGenBaseRenderer() {
    }

    @Override
    public WindGenBaseRenderState createRenderState() {
        return new WindGenBaseRenderState();
    }

    @Override
    public void extractRenderState(WindGenBaseBlockEntity blockEntity, WindGenBaseRenderState renderState, float partialTick, Vec3 cameraPosition, BlockEntityRenderState.@Nullable CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(blockEntity, renderState, partialTick, cameraPosition, breakProgress);
        renderState.extractUpperLight(blockEntity);
        renderState.ageInTicks = blockEntity.ticks + partialTick;
        renderState.facing = blockEntity.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        renderState.isMain = blockEntity.isMain();
        renderState.setupState = blockEntity.setupState;
        renderState.shutdownState = blockEntity.shutdownState;
    }

    @Override
    public void submit(WindGenBaseRenderState state, PoseStack poseStack, SubmitNodeCollector submitNodeCollector, CameraRenderState camera) {
        if (state.isMain) {
            poseStack.pushPose();
            var yRot = state.facing.toYRot();
            poseStack.pushPose();
            poseStack.translate(0, 1 / 16f, 0);
            poseStack.scale(1, 15 / 16f, 1);
            WindGenPillarRenderer.renderPillar(poseStack, submitNodeCollector, state.lightCoords, state.upperLight);
            poseStack.popPose();
            poseStack.translate(0.5f, 0f, 0.5f);
            poseStack.translate(0, 1.5f, 0);
            poseStack.mulPose(Axis.XP.rotationDegrees(180));
            poseStack.mulPose(Axis.YP.rotationDegrees(yRot));
            submitNodeCollector.submitModel(
                    WindGenBaseModel.MODEL,
                    state,
                    poseStack, R.textures.model.wind_gen, state.lightCoords, OverlayTexture.NO_OVERLAY,
                    0
            );
            poseStack.popPose();
        } else WindGenPillarRenderer.renderPillar(poseStack, submitNodeCollector, state.lightCoords, state.upperLight);
    }

    @Override
    public AABB getRenderBoundingBox(WindGenBaseBlockEntity blockEntity) {
        return blockEntity.getRenderBoundingBox();
    }

    @Override
    public boolean shouldRenderOffScreen(WindGenBaseBlockEntity blockEntity) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return Minecraft.getInstance().options.getEffectiveRenderDistance() * 16;
    }
}
