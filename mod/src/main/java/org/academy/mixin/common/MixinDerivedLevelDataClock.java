package org.academy.mixin.common;

import net.minecraft.world.level.storage.DerivedLevelData;
import org.academy.internal.server.time.TemporalDimensionClock;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DerivedLevelData.class)
public abstract class MixinDerivedLevelDataClock implements TemporalDimensionClock.DerivedData {
    @Unique
    private @Nullable TemporalDimensionClock academy$dimensionClock;

    @Override
    public void academy$attachDimensionClock(TemporalDimensionClock clock) {
        academy$dimensionClock = clock;
    }

    @Inject(method = "getGameTime", at = @At("HEAD"), cancellable = true)
    private void academy$readDimensionTime(CallbackInfoReturnable<Long> cir) {
        if (academy$dimensionClock != null) cir.setReturnValue(academy$dimensionClock.time());
    }

    @Inject(method = "setGameTime", at = @At("HEAD"))
    private void academy$setDimensionTime(long time, CallbackInfo ignoredCi) {
        if (academy$dimensionClock != null) academy$dimensionClock.setTime(time);
    }
}
