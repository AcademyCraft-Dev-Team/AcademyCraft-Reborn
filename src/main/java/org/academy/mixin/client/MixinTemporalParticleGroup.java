package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.particle.ItemPickupParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;
import org.academy.internal.client.time.TemporalParticleHistory;
import org.academy.internal.client.time.TemporalReplayClient;
import org.academy.internal.client.time.TemporalSpatialPresentation.ParticleClock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ParticleGroup.class)
public abstract class MixinTemporalParticleGroup {
    @Inject(method = "add", at = @At("RETURN"))
    private void academy$recordParticleBirth(Particle particle, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) TemporalParticleHistory.record(particle);
    }

    @WrapOperation(method = "tickParticle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/Particle;tick()V"))
    private void academy$tickParticleAtScale(Particle particle, Operation<Void> original) {
        // Pickup feedback uses the ordinary frame fraction and outlives the source entity.
        if (particle instanceof ItemPickupParticle) {
            original.call(particle);
            return;
        }
        boolean active = TemporalReplayClient.active();
        if (active && TemporalParticleHistory.hold(particle)) return;
        int ticks = ((ParticleClock) particle).academy$particleTicks();
        var source = active ? ((TemporalParticleHistory.Access) particle).academy$emitter() : null;
        var previous = source == null ? null : TemporalParticleHistory.swapEmitter(source);
        try {
            for (int i = 0; i < ticks && particle.isAlive(); i++) original.call(particle);
        } finally {
            if (source != null) TemporalParticleHistory.swapEmitter(previous);
        }
        if (active) TemporalParticleHistory.record(particle);
    }
}
