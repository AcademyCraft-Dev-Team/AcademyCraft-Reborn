package org.academy.mixin.client;

import org.academy.internal.client.render.erosion.TerrainLighting;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.model.light.data.QuadLightData", remap = false)
public abstract class MixinSodiumQuadLightData implements TerrainLighting.SodiumOutput {
    @Shadow
    @Final
    public int[] lm;
    @Shadow
    @Final
    public float[] br;

    @Override
    public void academy$light(int vertex, int light, float brightness) {
        lm[vertex] = light;
        br[vertex] = brightness;
    }
}
