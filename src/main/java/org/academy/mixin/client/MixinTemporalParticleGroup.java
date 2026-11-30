package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.particle.ItemPickupParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;
import org.academy.internal.client.time.TemporalSpatialPresentation.ParticleClock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ParticleGroup.class)
public abstract class MixinTemporalParticleGroup {
    @WrapOperation(method = "tickParticle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/Particle;tick()V"))
    private void academy$tickParticleAtScale(Particle particle, Operation<Void> original) {
        // Pickup feedback uses the ordinary frame fraction and outlives the source entity.
        if (particle instanceof ItemPickupParticle) {
            original.call(particle);
            return;
        }
        int ticks = ((ParticleClock) particle).academy$particleTicks();
        for (int i = 0; i < ticks && particle.isAlive(); i++) original.call(particle);
    }
}
