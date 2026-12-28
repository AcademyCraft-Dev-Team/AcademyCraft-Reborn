package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.academy.internal.client.ability.mentalout.ControlledItemInHandRendererBridge;
import org.academy.internal.client.ability.mentalout.PlayerControlClientState;
import org.academy.internal.client.animation.SkillCastAnimationClient;
import org.academy.internal.client.misaka.MisakaCarryClient;
import org.academy.internal.client.renderer.special.AbilityControlTabletSpecialRenderer;
import org.academy.internal.client.renderer.special.ImagPhaseDowsingRodSpecialRenderer;
import org.academy.internal.client.time.TemporalAnimationHistory;
import org.academy.internal.common.ability.mentalout.control.PlayerControlSessionManager;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public abstract class MixinItemInHandRenderer implements ControlledItemInHandRendererBridge {
    @Shadow
    private ItemStack mainHandItem;

    @Shadow
    private ItemStack offHandItem;

    @Override
    public void academy$submitControlledHands(
            AbstractClientPlayer player,
            PlayerControlSessionManager.TargetViewState state,
            float partialTick,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int packedLight
    ) {
        var previousMainHand = mainHandItem;
        var previousOffHand = offHandItem;
        mainHandItem = state.selectedItem();
        offHandItem = state.offhand();
        try {
            var attack = player.getAttackAnim(partialTick);
            ((ItemInHandRendererInvoker) this).academy$submitArmWithItem(
                    player,
                    partialTick,
                    PlayerControlClientState.controllerViewPitch(),
                    InteractionHand.MAIN_HAND,
                    attack,
                    mainHandItem,
                    0.0f,
                    poseStack,
                    collector,
                    packedLight
            );
            ((ItemInHandRendererInvoker) this).academy$submitArmWithItem(
                    player,
                    partialTick,
                    PlayerControlClientState.controllerViewPitch(),
                    InteractionHand.OFF_HAND,
                    0.0f,
                    offHandItem,
                    0.0f,
                    poseStack,
                    collector,
                    packedLight
            );
        } finally {
            mainHandItem = previousMainHand;
            offHandItem = previousOffHand;
        }
    }

    @Inject(method = "renderItem", at = @At("HEAD"), cancellable = true)
    private void hideMagneticWeaponInMainHand(
            LivingEntity entity,
            ItemStack stack,
            ItemDisplayContext displayContext,
            PoseStack ignoredPoseStack,
            SubmitNodeCollector ignoredCollector,
            int ignoredPackedLight,
            CallbackInfo ci
    ) {
        AbilityControlTabletSpecialRenderer.prepareItemRender(entity, stack, displayContext);
        ImagPhaseDowsingRodSpecialRenderer.prepareItemRender(entity, stack, displayContext);
        if (!(entity instanceof Avatar avatar)) return;
        var data = avatar.getData(AttachmentTypes.MAGNETIC_WEAPON_DATA.get());
        if (!data.active() || !data.hideMainHand()) return;
        var mainHandContext = avatar.getMainArm() == HumanoidArm.RIGHT
                ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        if (displayContext == mainHandContext) ci.cancel();
    }

    /**
     * While carrying a sister with empty hands, draw both FP arms in a hug pose
     * (vanilla only draws the main-hand arm when empty).
     */
    @Inject(method = "submitArmWithItem", at = @At("HEAD"), cancellable = true)
    private void academy$submitCarryArms(
            AbstractClientPlayer player,
            float ignoredFrameInterp,
            float ignoredXRot,
            InteractionHand hand,
            float attack,
            ItemStack itemStack,
            float inverseArmHeight,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int packedLight,
            CallbackInfo ci
    ) {
        if (!MisakaCarryClient.shouldApplyCarryArmPose(player)) {
            return;
        }
        if (!itemStack.isEmpty() || player.isInvisible() || player.isScoping() || attack > 0.0F) {
            return;
        }
        var arm = hand == InteractionHand.MAIN_HAND
                ? player.getMainArm()
                : player.getMainArm().getOpposite();
        poseStack.pushPose();
        try {
            MisakaCarryClient.applyFirstPersonCarryArm(poseStack, arm, inverseArmHeight);
            var isRight = arm != HumanoidArm.LEFT;
            var skin = player.getSkin().body().texturePath();
            var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getPlayerRenderer(player);
            if (isRight) {
                renderer.renderRightHand(
                        poseStack,
                        collector,
                        packedLight,
                        skin,
                        player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE),
                        player
                );
            } else {
                renderer.renderLeftHand(
                        poseStack,
                        collector,
                        packedLight,
                        skin,
                        player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE),
                        player
                );
            }
        } finally {
            poseStack.popPose();
        }
        ci.cancel();
    }

    @WrapMethod(method = "submitArmWithItem")
    private void academy$wrapSkillCastFirstPersonPose(
            AbstractClientPlayer player,
            float frameInterp,
            float xRot,
            InteractionHand hand,
            float attack,
            ItemStack itemStack,
            float inverseArmHeight,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int packedLight,
            Operation<Void> original
    ) {
        attack = TemporalAnimationHistory.firstPersonAttack(player, hand, attack);
        if (attack > 0.0F || player.isInvisible() || player.isScoping()
                || MisakaCarryClient.shouldApplyCarryArmPose(player)) {
            original.call(player, frameInterp, xRot, hand, attack, itemStack, inverseArmHeight,
                    poseStack, collector, packedLight);
            return;
        }
        // Biomechanical curved-elbow empty arm rendering (handles BOTH main empty hand and dual-arm empty offhand).
        if (SkillCastAnimationClient.trySubmitFirstPersonEmptyArm(
                player, hand, itemStack, this.mainHandItem, this.offHandItem,
                inverseArmHeight, poseStack, collector, packedLight
        )) {
            return;
        }
        // Wrap held-item shoulder-pivoted transform in a balanced push/pop so it NEVER leaks into the off-hand or caller.
        poseStack.pushPose();
        try {
            SkillCastAnimationClient.applyFirstPersonTransform(
                    player, hand, itemStack, this.mainHandItem, this.offHandItem, frameInterp, poseStack
            );
            original.call(player, frameInterp, xRot, hand, attack, itemStack, inverseArmHeight,
                    poseStack, collector, packedLight);
        } finally {
            poseStack.popPose();
        }
    }
}
