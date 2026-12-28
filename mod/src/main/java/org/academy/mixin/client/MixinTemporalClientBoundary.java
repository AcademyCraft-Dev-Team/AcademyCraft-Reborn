package org.academy.mixin.client;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.server.time.TemporalBoundaryProtection;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = {KeyboardHandler.class, MouseHandler.class, ClientLevel.class}, priority = 1)
public abstract class MixinTemporalClientBoundary {
    @Unique
    private static @Nullable CallbackInfo academy$temporalTickFallback(@Nullable CallbackInfo callback, Entity entity) {
        return TemporalBoundaryProtection.useMixinBoundary()
                ? TemporalClientRuntime.protectTickCallback(callback, entity) : callback;
    }

    @Unique
    private static @Nullable CallbackInfo academy$temporalInputFallback(@Nullable CallbackInfo callback) {
        return TemporalClientRuntime.protectInputFallback(callback);
    }
}
