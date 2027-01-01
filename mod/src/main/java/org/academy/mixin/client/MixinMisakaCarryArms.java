package org.academy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.academy.internal.client.misaka.MisakaCarryClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class MixinMisakaCarryArms {
    @Inject(method = "submitArmWithItem", at = @At("HEAD"), cancellable = true)
    private void academy$submitCarryArms(PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands,
                                         float ignoredPartialTick, float ignoredPitch, InteractionHand hand, float attack,
                                         ItemStack stack, float inverseArmHeight, PoseStack pose,
                                         SubmitNodeCollector collector, int light, CallbackInfo ci) {
        var avatar = player.avatarRenderState;
        if (avatar == null || !stack.isEmpty() || avatar.isInvisible || hands.isScoping || attack > 0
                || !MisakaCarryClient.shouldApplyCarryArmPose(avatar.id)) return;
        var arm = hand == InteractionHand.MAIN_HAND ? avatar.mainArm : avatar.mainArm.getOpposite();
        var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(avatar);
        var skin = avatar.skin.body().texturePath();
        pose.pushPose();
        try {
            MisakaCarryClient.applyFirstPersonCarryArm(pose, arm, inverseArmHeight);
            if (arm == HumanoidArm.RIGHT)
                renderer.renderRightHand(pose, collector, light, skin, avatar.showRightSleeve);
            else renderer.renderLeftHand(pose, collector, light, skin, avatar.showLeftSleeve);
        } finally {
            pose.popPose();
        }
        ci.cancel();
    }
}
