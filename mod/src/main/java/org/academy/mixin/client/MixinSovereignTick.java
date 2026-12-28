package org.academy.mixin.client;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.client.ability.InputSovereignty;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class MixinSovereignTick {
    @Inject(method = "baseTick", at = @At("RETURN"))
    private void academy$baseTick(CallbackInfo ignoredCi) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player) InputSovereignty.baseTick(player);
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;aiStep()V"))
    private void academy$beforeStep(CallbackInfo ignoredCi) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player) InputSovereignty.beforeStep(player);
    }
}
