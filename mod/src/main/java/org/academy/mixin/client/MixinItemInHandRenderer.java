package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.ClientHooks;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.internal.client.animation.SkillCastAnimationClient;
import org.academy.internal.client.animation.YsmAnimationClient;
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

    @Shadow private float mainHandHeight;
    @Shadow private float oMainHandHeight;
    @Shadow private float offHandHeight;
    @Shadow private float oOffHandHeight;

    @Shadow
    protected abstract void renderArmWithItem(AbstractClientPlayer player, float partialTick, float pitch,
                                              InteractionHand hand, float attack, ItemStack stack, float height,
                                              PoseStack pose, MultiBufferSource buffers, int light);

    @Unique
    private boolean academy$startedHands;

    @Inject(method = "renderHandsWithItems", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;getAttackAnim(F)F"))
    private void academy$markHands(CallbackInfo ci) {
        academy$startedHands = true;
    }

    @WrapMethod(method = "renderHandsWithItems")
    private void academy$restoreHands(float partialTick, PoseStack pose, MultiBufferSource.BufferSource buffers,
                                       LocalPlayer player, int light, Operation<Void> original) {
        academy$startedHands = false;
        original.call(partialTick, pose, buffers, player, light);
        if (academy$startedHands || !YsmAnimationClient.combinedRenderers() || player.isScoping()) return;
        var selection = ItemInHandRenderer.evaluateWhichHandsToRender(player);
        float height = Mth.lerp(partialTick, oMainHandHeight, mainHandHeight);
        if (!mainHandItem.isEmpty() && !player.isInvisible()) YsmAnimationClient.refreshHeldModel(player, light);
        if (!YsmAnimationClient.rendersHands(player)) {
            if (selection.renderMainHand && mainHandItem.isEmpty() && !player.isInvisible()
                    && academy$renderArmModel(player, pose, buffers, light, 1.0f - height,
                    player.getAttackAnim(partialTick), player.getMainArm())) {
                YsmAnimationClient.recordPlayerModel(player, true);
                buffers.endBatch();
            }
            return;
        }
        if (selection.renderMainHand) {
            academy$submitHand(player, InteractionHand.MAIN_HAND, partialTick, pose, buffers, light,
                    mainHandItem, height);
        }
        if (selection.renderOffHand) {
            academy$submitHand(player, InteractionHand.OFF_HAND, partialTick, pose, buffers, light,
                    offHandItem, Mth.lerp(partialTick, oOffHandHeight, offHandHeight));
        }
        buffers.endBatch();
    }

    @Unique
    private void academy$submitHand(LocalPlayer player, InteractionHand hand, float partialTick, PoseStack pose,
                                     MultiBufferSource buffers, int light, ItemStack stack, float height) {
        var swinging = player.swingingArm == null ? InteractionHand.MAIN_HAND : player.swingingArm;
        float attack = swinging == hand ? player.getAttackAnim(partialTick) : 0.0f;
        float pitch = player.getViewXRot(partialTick);
        if (!ClientHooks.renderSpecificFirstPersonHand(hand, pose, buffers, light, partialTick, pitch, attack,
                1.0f - height, stack)) {
            renderArmWithItem(player, partialTick, pitch, hand, attack, stack, 1.0f - height, pose, buffers, light);
        }
    }

    @Inject(method = "renderPlayerArm", at = @At("HEAD"), order = 900, cancellable = true)
    private void academy$offerHandModel(PoseStack pose, MultiBufferSource buffers, int light, float height, float attack,
                                        HumanoidArm arm, CallbackInfo ci) {
        var player = Minecraft.getInstance().player;
        if (player == null || !YsmAnimationClient.combinedRenderers()) return;
        boolean handled = academy$renderArmModel(player, pose, buffers, light, height, attack, arm);
        YsmAnimationClient.recordPlayerModel(player, handled);
        if (handled) ci.cancel();
    }

    @Unique
    private static boolean academy$renderArmModel(LocalPlayer player, PoseStack pose, MultiBufferSource buffers,
                                                   int light, float height, float attack, HumanoidArm arm) {
        float side = arm == HumanoidArm.RIGHT ? 1.0f : -1.0f;
        float phase = Mth.sqrt(attack) * Mth.PI;
        float swing = Mth.sin(phase);
        pose.pushPose();
        try {
            pose.translate(side * (0.64f - 0.3f * swing), 0.4f * Mth.sin(2.0f * phase) - 0.6f * (1.0f + height),
                    -0.72f - 0.4f * Mth.sin(attack * Mth.PI));
            pose.mulPose(Axis.YP.rotationDegrees(side * (45.0f + 70.0f * swing)));
            pose.mulPose(Axis.ZP.rotationDegrees(side * -20.0f * Mth.sin(attack * attack * Mth.PI)));
            pose.translate(-side, 3.6f, 3.5f);
            pose.mulPose(Axis.ZP.rotationDegrees(side * 120.0f));
            pose.mulPose(Axis.XP.rotationDegrees(200.0f));
            pose.mulPose(Axis.YP.rotationDegrees(side * -135.0f));
            pose.translate(side * 5.6f, 0.0f, 0.0f);
            return ClientHooks.renderSpecificFirstPersonArm(pose, buffers, light, player, arm);
        } finally {
            pose.popPose();
        }
    }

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
