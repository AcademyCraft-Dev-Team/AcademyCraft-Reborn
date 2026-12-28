package org.academy.mixin.client;

import net.minecraft.client.Minecraft;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Minecraft.class, priority = 2000)
public abstract class MixinMinecraftTimeImmunity {
    @Inject(method = "tick", at = @At("HEAD"))
    private void academy$beforeTemporalClientTick(CallbackInfo ignoredCi) {
        TemporalClientRuntime.beforeVanillaTick(Minecraft.class.cast(this));
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void academy$afterTemporalClientTick(CallbackInfo ignoredCi) {
        TemporalClientRuntime.afterVanillaTick(Minecraft.class.cast(this));
    }

    @Inject(method = "runTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/MouseHandler;handleAccumulatedMovement()V"))
    private void academy$beforeTemporalFrame(boolean advanceGameTime, CallbackInfo ignoredCi) {
        if (advanceGameTime) TemporalClientRuntime.beforeFrame(Minecraft.class.cast(this));
    }
}
