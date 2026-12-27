package org.academy.internal.client.renderer.special;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.internal.client.renderer.blockentity.OmniCraftingTableRenderer;


public final class OmniCraftingTableSpecialRenderer extends BlockEntityWithoutLevelRenderer {
    public static final OmniCraftingTableSpecialRenderer INSTANCE = new OmniCraftingTableSpecialRenderer();

    private OmniCraftingTableSpecialRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers,
                             int light, int overlay) {
        submit(pose, new SubmitNodeCollector(buffers), light, overlay, stack.hasFoil(), 0);
    }

    public void submit(PoseStack poseStack, SubmitNodeCollector nodeCollector, int packedLight, int packedOverlay, boolean hasFoil, int outlineColor) {
        poseStack.pushPose();
        {
            poseStack.scale(0.5f, 0.5f, 0.5f);
            poseStack.translate(0.5f, 0, 0.5f);
            poseStack.mulPose(Axis.XP.rotationDegrees(180));
            OmniCraftingTableRenderer.MODEL.resetPose();
            OmniCraftingTableRenderer.MODEL.render(poseStack, nodeCollector, packedLight, packedOverlay);
        }
        poseStack.popPose();
    }

}
