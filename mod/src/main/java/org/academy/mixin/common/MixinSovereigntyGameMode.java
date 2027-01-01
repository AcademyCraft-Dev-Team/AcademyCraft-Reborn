package org.academy.mixin.common;

import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionResult;
import org.academy.internal.server.ability.SovereigntyRecheck;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
abstract class MixinSovereigntyGameMode {
    @Inject(method = "useItem", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/CommonHooks;onItemRightClick"))
    private void academy$use(CallbackInfoReturnable<InteractionResult> ignoredCir) {
        SovereigntyRecheck.reached();
    }

    @Inject(method = "useItemOn", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/CommonHooks;onRightClickBlock"))
    private void academy$block(CallbackInfoReturnable<InteractionResult> ignoredCir) {
        SovereigntyRecheck.reached();
    }

    @Inject(method = "handleBlockBreakAction", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/CommonHooks;onLeftClickBlock"))
    private void academy$mine(CallbackInfo ignoredCi) {
        SovereigntyRecheck.reached();
    }
}
