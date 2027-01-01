package org.academy.mixin.client;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.InteractionResult;
import org.academy.internal.client.ability.ActionReplay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
abstract class MixinSovereigntyActions {
    @Inject(method = "attack", at = @At("HEAD"))
    private void academy$attack(CallbackInfo ignoredCi) {
        ActionReplay.markAttack();
    }

    @Inject(method = {"startDestroyBlock", "continueDestroyBlock"}, at = @At("HEAD"))
    private void academy$mine(CallbackInfoReturnable<Boolean> ignoredCir) {
        ActionReplay.markAttack();
    }

    @Inject(method = {"useItem", "useItemOn"}, at = @At("HEAD"))
    private void academy$use(CallbackInfoReturnable<InteractionResult> ignoredCir) {
        ActionReplay.markUse();
    }
}
