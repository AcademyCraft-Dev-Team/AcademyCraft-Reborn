package org.academy.internal.client.renderer.special;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.internal.client.renderer.blockentity.WirelessNodeRenderer;


public final class WirelessNodeSpecialRenderer extends BlockEntityWithoutLevelRenderer {
    public static final WirelessNodeSpecialRenderer INSTANCE = new WirelessNodeSpecialRenderer();

    private WirelessNodeSpecialRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers,
                             int light, int overlay) {
        submit(pose, new SubmitNodeCollector(buffers), light, overlay, stack.hasFoil(), 0);
    }

    public void submit(PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int packedLight, int packedOverlay, boolean p_387131_, int p_451703_) {
        poseStack.pushPose();
        poseStack.translate(0.5f, 0, 0.5f);
        poseStack.rotateAround(Axis.XP.rotationDegrees(180), 0, 0, 0);
        WirelessNodeRenderer.MODEL.resetPose();
        WirelessNodeRenderer.MODEL.render(poseStack, submitNodeCollector, packedLight, packedOverlay);
        poseStack.popPose();
    }

}
