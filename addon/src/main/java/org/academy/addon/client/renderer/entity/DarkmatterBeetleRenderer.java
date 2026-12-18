package org.academy.addon.client.renderer.entity;

import org.academy.addon.client.AddonResources;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.academy.addon.client.model.DistanceModelPolicy;
import org.academy.addon.client.model.DarkmatterCreatureModel;
import org.academy.addon.client.renderer.entity.state.DarkmatterCreatureRenderState;
import org.academy.addon.common.world.entity.ability.DarkmatterBeetle;

public final class DarkmatterBeetleRenderer extends MobRenderer<
        DarkmatterBeetle, DarkmatterCreatureRenderState, DarkmatterCreatureModel> {
    private final DarkmatterCreatureModel detailedModel;
    private final DarkmatterCreatureModel lowDetailModel;

    public DarkmatterBeetleRenderer(EntityRendererProvider.Context context) {
        super(context, new DarkmatterCreatureModel(
                DarkmatterCreatureModel.createBodyLayer().bakeRoot()), 0.45f);
        detailedModel = model;
        lowDetailModel = new DarkmatterCreatureModel(DarkmatterCreatureModel.createLowDetailBodyLayer().bakeRoot());
    }

    @Override
    public void submit(DarkmatterCreatureRenderState state, PoseStack poses,
                       SubmitNodeCollector collector, CameraRenderState camera) {
        model = DarkmatterCreatureModel.DETAIL_POLICY.detail(state.distanceToCameraSq) == DistanceModelPolicy.Detail.COARSE
                ? lowDetailModel : detailedModel;
        try {

            super.submit(state, poses, collector, camera);
        } finally {
            model = detailedModel;
        }
    }

    @Override
    public Identifier getTextureLocation(DarkmatterCreatureRenderState state) {
        return AddonResources.textures.darkmatter_beetle;
    }

    @Override
    public DarkmatterCreatureRenderState createRenderState() {
        return new DarkmatterCreatureRenderState();
    }

    @Override
    public void extractRenderState(DarkmatterBeetle entity,
                                   DarkmatterCreatureRenderState state,
                                   float partialTicks) {
        super.extractRenderState(entity, state, partialTicks);
        state.headModel = entity.headModel();
        state.torsoModel = entity.torsoModel();
        state.limbsModel = entity.limbsModel();
        state.additionalModel = entity.additionalModel();
        state.gammaCatalyzed = entity.gammaCatalyzed();
        state.swimming = entity.isInWater();
        state.aimYaw = Mth.wrapDegrees(entity.getYHeadRot() - entity.yBodyRot);
        state.aimPitch = entity.getXRot();
        state.attackProgress = entity.getSwingAnimation(partialTicks);
        state.animationPhaseSeed = entity.getId();
    }
}
