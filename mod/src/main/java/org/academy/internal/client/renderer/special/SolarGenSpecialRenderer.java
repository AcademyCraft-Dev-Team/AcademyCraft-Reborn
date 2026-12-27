package org.academy.internal.client.renderer.special;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import org.academy.api.client.render.state.SubmitNodeCollector;

import org.academy.api.client.resources.R;
import org.academy.internal.client.renderer.blockentity.WirelessNodeRenderer;
import org.academy.internal.client.renderer.blockentity.state.SolarGenRenderState;


import static org.academy.internal.client.renderer.blockentity.SolarGenRenderer.MODEL;

public final class SolarGenSpecialRenderer extends BlockEntityWithoutLevelRenderer {
    public static final SolarGenSpecialRenderer INSTANCE = new SolarGenSpecialRenderer();

    private SolarGenSpecialRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers,
                             int light, int overlay) {
        submit(pose, new SubmitNodeCollector(buffers), light, overlay, stack.hasFoil(), 0);
    }

    public void submit(PoseStack poseStack, SubmitNodeCollector nodeCollector, int packedLight, int packedOverlay, boolean p_387131_, int p_451703_) {
        poseStack.pushPose();
        poseStack.translate(0.5f, 1.5f, 0.5f);
        poseStack.mulPose(Axis.XP.rotationDegrees(180));
        MODEL.resetPose();
        nodeCollector.submitModel(MODEL, new SolarGenRenderState(), poseStack, RenderType.entityCutoutNoCull(R.textures.model.solar_gen), packedLight, packedOverlay, 0);
        poseStack.popPose();
    }

}
