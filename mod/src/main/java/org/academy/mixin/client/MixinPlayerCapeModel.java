package org.academy.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.model.player.PlayerCapeModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.academy.internal.client.animation.GeckoPlayerModelAdapter;
import org.academy.internal.client.animation.WingFlightAnimationClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(PlayerCapeModel.class)
abstract class MixinPlayerCapeModel {
    @ModifyArg(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V",
            at = @At(value = "INVOKE", target = "Lorg/joml/Quaternionf;rotateX(F)Lorg/joml/Quaternionf;"))
    private float academy$relativeCapePitch(float radians, @Local(argsOnly = true) AvatarRenderState state) {
        if (WingFlightAnimationClient.bonePose(state) == null) return radians;
        var model = PlayerCapeModel.class.cast(this);
        return GeckoPlayerModelAdapter.capePitch(radians, model.root().xRot + model.body.xRot);
    }
}
