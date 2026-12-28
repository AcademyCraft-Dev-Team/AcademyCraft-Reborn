package org.academy.mixin.common;

import net.minecraft.world.level.border.WorldBorder;
import org.academy.internal.server.time.TemporalDimensionClock;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.border.WorldBorder$MovingBorderExtent")
public abstract class MixinTemporalMovingBorder {
    @Shadow @Final private long lerpBegin;
    @Unique private TemporalDimensionClock.Border academy$clock;
    @Unique private long academy$offset;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void academy$startLerp(WorldBorder border, double ignoredFrom, double ignoredTo, long ignoredDuration, CallbackInfo ignoredCi) {
        academy$clock = (TemporalDimensionClock.Border) border;
        academy$offset = lerpBegin - academy$clock.academy$borderTime();
    }

    @Redirect(method = {"getSize", "getLerpRemainingTime"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/Util;getMillis()J"))
    private long academy$sampleTime() {
        return academy$clock.academy$borderTime() + academy$offset;
    }
}
