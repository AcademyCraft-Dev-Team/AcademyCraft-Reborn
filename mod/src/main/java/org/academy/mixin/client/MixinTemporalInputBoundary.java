package org.academy.mixin.client;

import org.academy.api.client.input.InputSystem;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = InputSystem.class, priority = 1, remap = false)
public abstract class MixinTemporalInputBoundary {
    @Unique
    private static CallbackInfo academy$temporalInputFallback(CallbackInfo callback) {
        return TemporalClientRuntime.protectInputFallback(callback);
    }
}
