package org.academy.internal.client.renderer.blockentity;

import net.minecraft.client.renderer.MultiBufferSource;
import software.bernie.geckolib.model.DefaultedBlockGeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import org.academy.api.client.render.state.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.level.block.entity.HibernationPodBlockEntity;
import org.jspecify.annotations.Nullable;

public final class HibernationPodRenderer
        extends GeoBlockRenderer<HibernationPodBlockEntity> {
    public HibernationPodRenderer(BlockEntityRendererProvider.Context context) {
        super(new DefaultedBlockGeoModel<>(AcademyCraft.academy("hibernation_pod")));
    }

    @Override
    public void render(HibernationPodBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light, int overlay) {
        if (!blockEntity.isMain()) return;
        poseStack.pushPose();
        poseStack.translate(0.001F, 0, 0.001F);
        poseStack.scale(0.998F, 1, 0.998F);
        super.render(blockEntity, partialTick, poseStack, buffers, light, overlay);
        poseStack.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(HibernationPodBlockEntity blockEntity) {
        return blockEntity.getRenderBoundingBox();
    }

}
