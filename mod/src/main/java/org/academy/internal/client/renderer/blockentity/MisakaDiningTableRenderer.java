package org.academy.internal.client.renderer.blockentity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import org.academy.api.client.render.state.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.entity.BlockEntityTypes;
import org.academy.internal.common.world.level.block.entity.MisakaDiningTableBlockEntity;
import org.jspecify.annotations.Nullable;

public final class MisakaDiningTableRenderer
        extends GeoBlockRenderer<MisakaDiningTableBlockEntity> {
    private static final float SERVING_SCALE = 0.72f;
    private ItemStack serving = ItemStack.EMPTY;

    public MisakaDiningTableRenderer(BlockEntityRendererProvider.Context context) {
        super(BlockEntityTypes.MISAKA_DINING_TABLE.get());
    }

    @Override
    public void render(MisakaDiningTableBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light, int overlay) {
        super.render(blockEntity, partialTick, poseStack, buffers, light, overlay);
        if (!blockEntity.hasFood()) return;
        if (serving.isEmpty()) serving = Items.MISAKA_TOWER.get().getDefaultInstance();
        poseStack.pushPose();
        poseStack.translate(0.5, 13.0 / 16.0, 0.5);
        poseStack.scale(SERVING_SCALE, SERVING_SCALE, SERVING_SCALE);
        Minecraft.getInstance().getItemRenderer().renderStatic(serving, ItemDisplayContext.FIXED, light,
                OverlayTexture.NO_OVERLAY, poseStack, buffers, blockEntity.getLevel(), 0);
        poseStack.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(MisakaDiningTableBlockEntity table) {
        return new AABB(table.getBlockPos()).expandTowards(0, 0.25, 0);
    }
}
