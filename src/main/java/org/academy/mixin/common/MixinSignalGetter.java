package org.academy.mixin.common;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.SignalGetter;
import org.academy.internal.common.ability.electromaster.skills.lv3.CurrentRecharge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SignalGetter.class)
public interface MixinSignalGetter {
    @Inject(method = "getSignal", at = @At("RETURN"), cancellable = true)
    private void academy$getCurrentRechargeWeakSignal(BlockPos pos, Direction direction, CallbackInfoReturnable<Integer> cir) {
        if ((Object) this instanceof Level level && CurrentRecharge.Server.hasArtificialSignal(level, pos)) {
            cir.setReturnValue(15);
        }
    }

    @Inject(method = "hasNeighborSignal", at = @At("HEAD"), cancellable = true)
    private void academy$hasCurrentRechargeSignal(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Level level && CurrentRecharge.Server.hasArtificialSignal(level, pos)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getBestNeighborSignal", at = @At("HEAD"), cancellable = true)
    private void academy$getCurrentRechargeSignal(BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        if ((Object) this instanceof Level level && CurrentRecharge.Server.hasArtificialSignal(level, pos)) {
            cir.setReturnValue(15);
        }
    }
}
