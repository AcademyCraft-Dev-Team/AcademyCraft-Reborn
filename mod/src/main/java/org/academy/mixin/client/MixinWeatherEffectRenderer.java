package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.client.time.TemporalWeatherPresentation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(WeatherEffectRenderer.class)
public abstract class MixinWeatherEffectRenderer {
    @Unique
    private double academy$weatherTime;

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void academy$sampleWeatherTime(ClientLevel level, float partialTick, Vec3 ignoredCamera,
                                           WeatherRenderState ignoredState, CallbackInfo ignoredCi) {
        academy$weatherTime = TemporalWeatherPresentation.sample(level, partialTick);
    }

    @ModifyArgs(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/WeatherEffectRenderer;createRainColumnInstance(Lnet/minecraft/util/RandomSource;JIIIIIF)Lnet/minecraft/client/renderer/WeatherEffectRenderer$ColumnInstance;"))
    private void academy$applyRainTime(Args args) {
        academy$applyWeatherTime(args);
    }

    @ModifyArgs(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/WeatherEffectRenderer;createSnowColumnInstance(Lnet/minecraft/util/RandomSource;JIIIIIF)Lnet/minecraft/client/renderer/WeatherEffectRenderer$ColumnInstance;"))
    private void academy$applySnowTime(Args args) {
        academy$applyWeatherTime(args);
    }

    @Unique
    private void academy$applyWeatherTime(Args args) {
        long whole = (long) Math.floor(academy$weatherTime);
        args.set(1, whole);
        args.set(7, (float) (academy$weatherTime - whole));
    }
}
