package org.academy.mixin.common;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.academy.internal.server.time.TemporalBoundaryProtection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerLevel.class, priority = 1)
public abstract class MixinTemporalServerBoundary {
    @Unique
    private static CallbackInfo academy$temporalTickFallback(CallbackInfo callback, Entity entity) {
        return TemporalBoundaryProtection.useMixinBoundary()
                ? TemporalBoundaryProtection.protectTickCallback(callback, entity) : callback;
    }
}
