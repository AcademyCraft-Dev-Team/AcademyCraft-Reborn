package org.academy.mixin.client;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import org.academy.internal.client.time.TemporalParticleHistory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleEngine.class)
public abstract class MixinTemporalParticleEngine {
    @Inject(method = "tick", at = @At("HEAD"))
    private void academy$restoreParticleHistory(CallbackInfo ignoredCi) {
        TemporalParticleHistory.beginTick(ParticleEngine.class.cast(this));
    }

    @Inject(method = "add", at = @At("HEAD"), cancellable = true)
    private void academy$filterReplaySpawns(Particle particle, CallbackInfo ci) {
        if (TemporalParticleHistory.suppressSpawn(particle)) ci.cancel();
    }

    @Inject(method = "clearParticles", at = @At("HEAD"))
    private void academy$clearParticleHistory(CallbackInfo ignoredCi) {
        TemporalParticleHistory.clear();
    }
}
