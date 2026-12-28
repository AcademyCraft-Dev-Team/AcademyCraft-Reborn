package org.academy.mixin.client;

import org.academy.api.client.input.InputSystem;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = InputSystem.class, priority = 1, remap = false)
public abstract class MixinTemporalInputBoundary {
    @Unique
    private static @Nullable CallbackInfo academy$temporalInputFallback(@Nullable CallbackInfo callback) {
        return TemporalClientRuntime.protectInputFallback(callback);
    }
}
