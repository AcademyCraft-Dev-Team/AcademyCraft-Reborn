package org.academy.addon.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import org.academy.addon.client.AddonResources;
import org.academy.addon.client.model.DarkmatterCreatureModel;
import org.academy.addon.client.model.DistanceModelPolicy;
import org.academy.addon.common.world.entity.ability.DarkmatterBeetle;

public final class DarkmatterBeetleRenderer extends MobRenderer<
        DarkmatterBeetle, DarkmatterCreatureModel> {
    private final DarkmatterCreatureModel detailedModel;
    private final DarkmatterCreatureModel lowDetailModel;

    public DarkmatterBeetleRenderer(EntityRendererProvider.Context context) {
        super(context, new DarkmatterCreatureModel(
                DarkmatterCreatureModel.createBodyLayer().bakeRoot()), 0.45f);
        detailedModel = model;
        lowDetailModel = new DarkmatterCreatureModel(DarkmatterCreatureModel.createLowDetailBodyLayer().bakeRoot());
    }

    @Override
    public void render(DarkmatterBeetle entity, float yaw, float partialTick, PoseStack poses,
                       MultiBufferSource buffers, int light) {
        var detail = DarkmatterCreatureModel.DETAIL_POLICY.detail(entityRenderDispatcher.distanceToSqr(entity));
        model = detail == DistanceModelPolicy.Detail.COARSE ? lowDetailModel : detailedModel;
        try {
            super.render(entity, yaw, partialTick, poses, buffers, light);
        } finally {
            model = detailedModel;
        }
    }

    @Override
    public ResourceLocation getTextureLocation(DarkmatterBeetle entity) {
        return AddonResources.textures.darkmatter_beetle;
    }
}
