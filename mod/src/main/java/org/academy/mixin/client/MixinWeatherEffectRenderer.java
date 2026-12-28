package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.academy.internal.client.time.TemporalWeatherPresentation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
public abstract class MixinWeatherEffectRenderer {
    @Shadow private ClientLevel level;
    @Unique private int academy$weatherTick;

    @WrapMethod(method = "renderSnowAndRain")
    private void academy$renderWeather(LightTexture light, float partialTick, double x, double y, double z,
                                        Operation<Void> original) {
        double time = TemporalWeatherPresentation.sample(level, partialTick);
        long whole = (long) Math.floor(time);
        academy$weatherTick = (int) whole;
        original.call(light, (float) (time - whole), x, y, z);
    }

    @WrapMethod(method = "tickRain")
    private void academy$tickWeather(Camera camera, Operation<Void> original) {
        TemporalWeatherPresentation.dispatchEffects(level, time -> {
            academy$weatherTick = (int) time;
            original.call(camera);
        });
    }

    @ModifyExpressionValue(method = {"renderSnowAndRain", "tickRain"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;ticks:I"))
    private int academy$sampleWeatherTime(int ignoredOriginal) {
        return academy$weatherTick;
    }
}
