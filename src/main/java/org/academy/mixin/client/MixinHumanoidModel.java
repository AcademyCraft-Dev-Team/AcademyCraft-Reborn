package org.academy.mixin.client;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import org.academy.internal.client.animation.GeckoPlayerModelAdapter;
import org.academy.internal.client.animation.KinematicPlayerRig;
import org.academy.internal.client.animation.SkillCastAnimationClient;
import org.academy.internal.client.animation.WingFlightAnimationClient;
import org.academy.internal.client.misaka.MisakaCarryClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies the authored full-body wing pose and articulated curved-joint skill poses
 * to player and matching armor models.
 */
@Mixin(HumanoidModel.class)
public abstract class MixinHumanoidModel {
    /**
     * Always clears stale per-part curved bend fields at the start of every {@code setupAnim}
     * so shared PlayerModel/ArmorModel instances never leak articulated bends across entities or idle frames.
     */
    @Inject(
            method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",
            at = @At("HEAD")
    )
    private void academy$clearCurvedJointBends(HumanoidRenderState state, CallbackInfo ci) {
        KinematicPlayerRig.clearBends((HumanoidModel<?>) (Object) this);
        if (state instanceof net.minecraft.client.renderer.entity.state.ZombieRenderState) {
            var wounds = state.getRenderData(org.academy.internal.client.render.erosion.ErodedZombieModel.WOUNDS);
            org.academy.internal.client.render.erosion.ErodedZombieModel.apply((HumanoidModel<?>)(Object)this,
                    wounds == null ? java.util.Map.of() : wounds);
        }
    }

    @Inject(
            method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",
            at = @At("RETURN")
    )
    private void academy$applyWingFlightAnimation(
            HumanoidRenderState state,
            CallbackInfo ci
    ) {
        if (!(state instanceof AvatarRenderState avatarState)) return;
        var snapshots = WingFlightAnimationClient.bonePose(avatarState);
        if (snapshots == null) {
            org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose.capture(avatarState.id, (HumanoidModel<?>) (Object) this);
            return;
        }

        var model = (HumanoidModel<?>) (Object) this;
        var mainArm = state.mainArm;
        var vanillaMainArmPose = model.getArm(mainArm).storePose();
        var vanillaOffhandArmPose = model.getArm(mainArm.getOpposite()).storePose();
        var mainHandUse = state.isUsingItem && state.useItemHand == InteractionHand.MAIN_HAND;
        var mainHandAttack = state.attackTime > 0.0f && state.attackArm == mainArm;
        var mainArmPose = mainArm == HumanoidArm.RIGHT
                ? state.rightArmPose
                : state.leftArmPose;

        academy$resetFlightParts(model);
        GeckoPlayerModelAdapter.apply(model, snapshots);

        // The Gecko clip is the body base pose. Player look and active hand actions
        // remain vanilla overlays, so flying does not lock the head or held item.
        model.head.xRot += state.xRot * (float) (Math.PI / 180.0);
        model.head.yRot += state.yRot * (float) (Math.PI / 180.0);
        if (mainHandUse || mainHandAttack) {
            model.getArm(mainArm).loadPose(vanillaMainArmPose);
            if (mainHandUse && mainArmPose.isTwoHanded()) {
                model.getArm(mainArm.getOpposite()).loadPose(vanillaOffhandArmPose);
            }
        }
        org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose.capture(avatarState.id, model);
    }

    @Inject(
            method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",
            at = @At("RETURN"),
            order = 1500
    )
    private void academy$applySkillCastPose(HumanoidRenderState state, CallbackInfo ci) {
        if (!(state instanceof AvatarRenderState avatarState)) {
            return;
        }
        var model = (HumanoidModel<?>) (Object) this;
        if (SkillCastAnimationClient.applyUpperBodyOverlay(model, avatarState)) {
            org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose.capture(avatarState.id, model);
        }
    }

    @Inject(
            method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",
            at = @At("RETURN"),
            order = 2000
    )
    private void academy$applyMisakaCarryArmPose(HumanoidRenderState state, CallbackInfo ci) {
        if (!(state instanceof AvatarRenderState avatarState)) {
            return;
        }
        if (!MisakaCarryClient.shouldApplyCarryArmPose(avatarState.id)) {
            return;
        }
        if (state.isUsingItem || state.attackTime > 0.0F) {
            return;
        }
        var model = (HumanoidModel<?>) (Object) this;
        MisakaCarryClient.applyCarryArmPose(model);
        org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose.capture(avatarState.id, model);
    }

    @Unique
    private void academy$resetFlightParts(HumanoidModel<?> model) {
        model.root().resetPose();
        model.head.resetPose();
        model.hat.resetPose();
        model.body.resetPose();
        model.rightArm.resetPose();
        model.leftArm.resetPose();
        model.rightLeg.resetPose();
        model.leftLeg.resetPose();
    }
}
