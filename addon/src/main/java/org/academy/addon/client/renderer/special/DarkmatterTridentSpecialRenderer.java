package org.academy.addon.client.renderer.special;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.TridentModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import static org.academy.AcademyCraft.academy;

public final class DarkmatterTridentSpecialRenderer extends BlockEntityWithoutLevelRenderer {
    public static final ResourceLocation TEXTURE = academy("textures/entity/darkmatter_trident.png");

    private final TridentModel model;

    public DarkmatterTridentSpecialRenderer(Minecraft client) {
        super(client.getBlockEntityRenderDispatcher(), client.getEntityModels());
        model = new TridentModel(client.getEntityModels().bakeLayer(ModelLayers.TRIDENT));
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                             MultiBufferSource buffers, int light, int overlay) {
        poses.pushPose();
        poses.scale(1, -1, -1);
        var consumer = ItemRenderer.getFoilBufferDirect(buffers, model.renderType(TEXTURE), false, stack.hasFoil());
        model.renderToBuffer(poses, consumer, light, overlay);
        poses.popPose();
    }
}
