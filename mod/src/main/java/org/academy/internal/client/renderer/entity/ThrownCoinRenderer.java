package org.academy.internal.client.renderer.entity;

import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.client.render.state.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import org.academy.api.client.render.state.CameraRenderState;
import net.minecraft.util.Mth;
import org.academy.api.common.util.MathUtil;
import org.academy.internal.client.renderer.entity.state.ThrownCoinRenderState;
import org.academy.internal.common.world.entity.projectile.ThrownCoin;

public class ThrownCoinRenderer extends EntityRenderer<ThrownCoin, ThrownCoinRenderState> {

    public ThrownCoinRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void submit(ThrownCoinRenderState renderState, PoseStack poseStack, SubmitNodeCollector nodeCollector, CameraRenderState cameraRenderState) {
        poseStack.pushPose();
        poseStack.mulPose(Axis.YN.rotationDegrees(renderState.yRot));
        poseStack.mulPose(Axis.XP.rotationDegrees(renderState.angle * 50));
        poseStack.translate(0, -0.125f, 0);
        var minecraft = Minecraft.getInstance();
        ItemEntityRenderer.renderMultipleFromCount(minecraft.getItemRenderer(), poseStack, nodeCollector.buffers(),
                renderState.lightCoords, renderState.item, MathUtil.RANDOM_SOURCE, minecraft.level);
        poseStack.popPose();
    }

    @Override
    public ThrownCoinRenderState createRenderState() {
        return new ThrownCoinRenderState();
    }

    @Override
    public void extractRenderState(ThrownCoin entity, ThrownCoinRenderState reusedState, float partialTick) {
        super.extractRenderState(entity, reusedState, partialTick);
        reusedState.angle = Mth.lerp(partialTick, entity.angleOld, entity.angle);
        reusedState.yRot = entity.getYRot();
        reusedState.item = entity.getItem();
    }
}
