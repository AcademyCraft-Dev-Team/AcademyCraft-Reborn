package org.academy.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.util.Mth;
import org.academy.api.client.render.state.AvatarRenderState;
import org.academy.internal.client.animation.EntityRenderContext;
import org.academy.internal.client.animation.GeckoPlayerModelAdapter;
import org.academy.internal.client.animation.WingFlightAnimationClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CapeLayer.class)
abstract class MixinCapeLayer {
    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;FFFFFF)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"))
    private void academy$attachToBack(PoseStack pose, MultiBufferSource ignoredBuffer, int ignoredLight,
                                      AbstractClientPlayer player, float ignoredWalk, float ignoredSpeed,
                                      float ignoredPartialTick, float ignoredAge, float ignoredYaw,
                                      float ignoredPitch, CallbackInfo ignoredCi) {
        if (EntityRenderContext.current(player) instanceof AvatarRenderState state
                && WingFlightAnimationClient.bonePose(state) != null) {
            CapeLayer.class.cast(this).getParentModel().body.translateAndRotate(pose);
        }
    }

    @ModifyArg(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;FFFFFF)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/math/Axis;rotationDegrees(F)Lorg/joml/Quaternionf;", ordinal = 0))
    private float academy$relativeCapePitch(float degrees, @Local(argsOnly = true) AbstractClientPlayer player) {
        if (!(EntityRenderContext.current(player) instanceof AvatarRenderState state)
                || WingFlightAnimationClient.bonePose(state) == null) return degrees;
        float pitch = CapeLayer.class.cast(this).getParentModel().body.xRot;
        return GeckoPlayerModelAdapter.capePitch(degrees * Mth.DEG_TO_RAD, pitch) * Mth.RAD_TO_DEG;
    }
}
