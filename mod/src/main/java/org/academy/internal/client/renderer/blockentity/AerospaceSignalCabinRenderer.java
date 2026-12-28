package org.academy.internal.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.AABB;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.level.block.entity.AerospaceSignalCabinBlockEntity;
import software.bernie.geckolib.model.DefaultedBlockGeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

public final class AerospaceSignalCabinRenderer
        extends GeoBlockRenderer<AerospaceSignalCabinBlockEntity> {
    public AerospaceSignalCabinRenderer(BlockEntityRendererProvider.Context context) {
        super(new DefaultedBlockGeoModel<>(AcademyCraft.academy("aerospace_signal_cabin")));
    }

    @Override
    public void render(AerospaceSignalCabinBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light, int overlay) {
        if (!blockEntity.isMain()) return;
        super.render(blockEntity, partialTick, poseStack, buffers, light, overlay);
    }

    @Override
    public AABB getRenderBoundingBox(AerospaceSignalCabinBlockEntity blockEntity) {
        return blockEntity.getRenderBoundingBox();
    }

}
