package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import org.academy.api.client.render.state.AvatarRenderState;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.internal.client.animation.EntityRenderContext;
import org.academy.internal.client.animation.GeckoPlayerModelAdapter;
import org.academy.internal.client.animation.KinematicPlayerRig;
import org.academy.internal.client.animation.SkillCastAnimationClient;
import org.academy.internal.client.animation.ViltrumiteFlightCompat;
import org.academy.internal.client.animation.WingFlightAnimationClient;
import org.academy.internal.client.misaka.MisakaCarryClient;
import org.academy.internal.client.render.erosion.ErodedZombieModel;
import org.academy.internal.client.time.TemporalAnimationHistory;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import software.bernie.geckolib.animation.state.BoneSnapshot;

import java.util.Map;

@Mixin(HumanoidModel.class)
public abstract class MixinHumanoidModel {
    @Unique
    private boolean academy$modifiedPose;

    @Unique
    protected final boolean academy$protectPlayerPose(LivingEntity entity) {
        return academy$modifiedPose && ViltrumiteFlightCompat.isIdle(entity);
    }

    @ModifyExpressionValue(method = "prepareMobModel(Lnet/minecraft/world/entity/LivingEntity;FFF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getSwimAmount(F)F"))
    private float academy$swimAmount(float vanilla, @Local(argsOnly = true) LivingEntity entity) {
        return EntityRenderContext.current(entity) instanceof AvatarRenderState state ? state.swimAmount : vanilla;
    }

    @ModifyExpressionValue(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isVisuallySwimming()Z"))
    private boolean academy$swimming(boolean vanilla, @Local(argsOnly = true) LivingEntity entity) {
        return EntityRenderContext.current(entity) instanceof AvatarRenderState state ? state.isVisuallySwimming : vanilla;
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void academy$resetPose(LivingEntity entity, float ignoredWalk, float ignoredSpeed, float ignoredAge, float ignoredYaw, float ignoredPitch, CallbackInfo ignoredCi) {
        HumanoidModel<?> model = HumanoidModel.class.cast(this);
        if (academy$modifiedPose) {
            academy$resetParts(model);
            academy$modifiedPose = false;
        }
        KinematicPlayerRig.clearBends(model);
        if (entity instanceof Zombie zombie) {
            var wounds = zombie.getExistingDataOrNull(AttachmentTypes.ZOMBIE_EROSION.get());
            ErodedZombieModel.apply(model, wounds == null ? Map.of() : wounds, zombie);
        }
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("RETURN"))
    private void academy$applyPose(LivingEntity entity, float ignoredWalk, float ignoredSpeed, float ignoredAge, float yaw, float pitch, CallbackInfo ignoredCi) {
        if (!(entity instanceof AbstractClientPlayer player)
                || !(EntityRenderContext.current(player) instanceof AvatarRenderState state)) return;
        HumanoidModel<?> model = HumanoidModel.class.cast(this);
        var preview = EntityRenderContext.isInventoryPreview(player);
        if (preview || !TemporalAnimationHistory.playing(player)) {
            state.xRot = pitch;
            state.yRot = yaw;
            state.leftArmPose = model.leftArmPose;
            state.rightArmPose = model.rightArmPose;
        }

        var snapshots = WingFlightAnimationClient.bonePose(state);
        if (snapshots != null) {
            academy$applyWingFlight(model, state, snapshots);
            academy$modifiedPose = true;
        }
        if (SkillCastAnimationClient.applyUpperBodyOverlay(model, state)) academy$modifiedPose = true;
        if (!state.isUsingItem && state.swingAnimation <= 0 && MisakaCarryClient.shouldApplyCarryArmPose(state.id)) {
            MisakaCarryClient.applyCarryArmPose(model);
            academy$modifiedPose = true;
        }
        if (snapshots != null) GeckoPlayerModelAdapter.applyRoot(model, snapshots);
        if (academy$modifiedPose) model.hat.copyFrom(model.head);
        if (!preview) {
            ForcedEvolution.Client.pose(model, state);
            HumanoidSurfacePose.capture(state.id, model);
        }
    }

    @Unique
    private static void academy$applyWingFlight(HumanoidModel<?> model, AvatarRenderState state,
                                                Map<String, BoneSnapshot> snapshots) {
        var rightHanded = state.mainArm == HumanoidArm.RIGHT;
        var main = rightHanded ? model.rightArm : model.leftArm;
        var off = rightHanded ? model.leftArm : model.rightArm;
        var mainPose = main.storePose();
        var offPose = off.storePose();
        var using = state.isUsingItem && state.useItemHand == InteractionHand.MAIN_HAND;
        var attacking = state.swingAnimation > 0 && state.currentSwing != null
                && state.currentSwing.asArm(state.mainArm) == state.mainArm;
        var armPose = rightHanded ? state.rightArmPose : state.leftArmPose;

        academy$resetParts(model);
        GeckoPlayerModelAdapter.applyLocal(model, snapshots);
        model.head.xRot += (float) Math.toRadians(state.xRot);
        model.head.yRot += (float) Math.toRadians(state.yRot);
        if (using || attacking) {
            main.loadPose(mainPose);
            if (using && armPose.isTwoHanded()) off.loadPose(offPose);
        }
    }

    @Unique
    private static void academy$resetParts(HumanoidModel<?> model) {
        model.head.resetPose();
        model.hat.resetPose();
        model.body.resetPose();
        model.rightArm.resetPose();
        model.leftArm.resetPose();
        model.rightLeg.resetPose();
        model.leftLeg.resetPose();
    }
}
