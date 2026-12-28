package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.internal.client.animation.SkillCastAnimationClient;
import org.academy.internal.client.misaka.MisakaCarryClient;
import org.academy.internal.client.renderer.special.AbilityControlTabletSpecialRenderer;
import org.academy.internal.client.renderer.special.ImagPhaseDowsingRodSpecialRenderer;
import org.academy.internal.client.time.TemporalAnimationHistory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
abstract class MixinItemInHandRenderer {
    @Shadow
    private ItemStack mainHandItem;

    @Shadow
    private ItemStack offHandItem;

    @Inject(method = "renderItem", at = @At("HEAD"))
    private void academy$prepareHeldItem(LivingEntity entity, ItemStack stack, ItemDisplayContext display,
                                         boolean ignoredLeft, PoseStack ignoredPose, MultiBufferSource ignoredBuffers,
                                         int ignoredLight, CallbackInfo ignoredCi) {
        if (!display.firstPerson()) return;
        AbilityControlTabletSpecialRenderer.prepareItemRender(entity, stack, display);
        ImagPhaseDowsingRodSpecialRenderer.prepareItemRender(entity, stack, display);
    }

    @WrapMethod(method = "renderArmWithItem")
    private void academy$renderArm(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand,
                                   float attack, ItemStack stack, float height, PoseStack pose, MultiBufferSource buffers,
                                   int light, Operation<Void> original) {
        attack = TemporalAnimationHistory.firstPersonAttack(player, hand, attack);
        if (attack <= 0 && !player.isInvisible() && !player.isScoping()) {
            if (MisakaCarryClient.shouldApplyCarryArmPose(player)) {
                if (stack.isEmpty() && academy$renderCarryArm(player, hand, height, pose, buffers, light)) return;
            } else {
                if (SkillCastAnimationClient.trySubmitFirstPersonEmptyArm(player, hand, stack, mainHandItem, offHandItem,
                        height, pose, new SubmitNodeCollector(buffers), light)) return;
                pose.pushPose();
                try {
                    SkillCastAnimationClient.applyFirstPersonTransform(player, hand, stack, mainHandItem, offHandItem,
                            partialTick, pose);
                    original.call(player, partialTick, pitch, hand, attack, stack, height, pose, buffers, light);
                } finally {
                    pose.popPose();
                }
                return;
            }
        }
        original.call(player, partialTick, pitch, hand, attack, stack, height, pose, buffers, light);
    }

    @Unique
    private static boolean academy$renderCarryArm(AbstractClientPlayer player, InteractionHand hand, float height,
                                                  PoseStack pose, MultiBufferSource buffers, int light) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) {
            return false;
        }
        var arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        pose.pushPose();
        try {
            MisakaCarryClient.applyFirstPersonCarryArm(pose, arm, height);
            if (arm == HumanoidArm.RIGHT) renderer.renderRightHand(pose, buffers, light, player);
            else renderer.renderLeftHand(pose, buffers, light, player);
        } finally {
            pose.popPose();
        }
        return true;
    }
}
