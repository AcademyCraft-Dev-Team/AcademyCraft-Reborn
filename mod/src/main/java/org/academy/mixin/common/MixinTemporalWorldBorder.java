package org.academy.mixin.common;

import net.minecraft.Util;
import net.minecraft.world.level.border.WorldBorder;
import org.academy.internal.server.time.TemporalDimensionClock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldBorder.class)
public abstract class MixinTemporalWorldBorder implements TemporalDimensionClock.Border {
    @Unique private long academy$logicalMillis = Long.MIN_VALUE;

    @Override
    public void academy$enableLogicalClock() {
        if (academy$logicalMillis == Long.MIN_VALUE) academy$logicalMillis = Util.getMillis();
    }

    @Override
    public long academy$borderTime() {
        return academy$logicalMillis == Long.MIN_VALUE ? Util.getMillis() : academy$logicalMillis;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void academy$advanceBorderTime(CallbackInfo ignoredCi) {
        if (academy$logicalMillis != Long.MIN_VALUE) academy$logicalMillis += 50L;
    }
}
