package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.academy.internal.client.animation.SkillCastAnimationClient;
import org.academy.internal.client.misaka.MisakaCarryClient;
import org.academy.internal.client.time.TemporalAnimationHistory;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class MixinItemInHandRenderer {
    @WrapMethod(method = "submitArmWithItem")
    private void academy$submitCastArm(PlayerRenderState state, FirstPersonHandsAndItemsRenderState hands,
                                       float partialTick, float pitch, InteractionHand hand, float attack, ItemStack stack,
                                       float height, PoseStack pose, SubmitNodeCollector collector, int light,
                                       Operation<Void> original) {
        var player = Minecraft.getInstance().player;
        if (player != null && state.avatarRenderState != null && state.avatarRenderState.id == player.getId()) {
            attack = TemporalAnimationHistory.firstPersonAttack(player, hand, attack);
            if (attack <= 0 && !player.isInvisible() && !hands.isScoping && !MisakaCarryClient.shouldApplyCarryArmPose(player)) {
                if (SkillCastAnimationClient.trySubmitFirstPersonEmptyArm(player, hand, stack, hands.mainHandItem,
                        hands.offHandItem, height, pose, collector, light)) return;
                pose.pushPose();
                try {
                    SkillCastAnimationClient.applyFirstPersonTransform(player, hand, stack, hands.mainHandItem,
                            hands.offHandItem, partialTick, pose);
                    original.call(state, hands, partialTick, pitch, hand, attack, stack, height, pose, collector, light);
                } finally {
                    pose.popPose();
                }
                return;
            }
        }
        original.call(state, hands, partialTick, pitch, hand, attack, stack, height, pose, collector, light);
    }
}
