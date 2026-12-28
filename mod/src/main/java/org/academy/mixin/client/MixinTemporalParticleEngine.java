package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.ItemPickupParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.SingleQuadParticle;
import org.academy.internal.client.time.TemporalParticleHistory;
import org.academy.internal.client.time.TemporalReplayClient;
import org.academy.internal.client.time.TemporalSpatialPresentation.ParticleClock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Queue;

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

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Ljava/util/Queue;add(Ljava/lang/Object;)Z"))
    private boolean academy$recordParticleBirth(Queue<Particle> queue, Object value, Operation<Boolean> original) {
        boolean added = original.call(queue, value);
        if (added) TemporalParticleHistory.record((Particle) value);
        return added;
    }

    @WrapOperation(method = "tickParticle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/Particle;tick()V"))
    private void academy$tickParticleAtScale(Particle particle, Operation<Void> original) {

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

    @WrapOperation(
            method = "render(Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;Ljava/util/function/Predicate;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/particle/Particle;render(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/client/Camera;F)V")
    )
    private void academy$renderParticleAtPhase(Particle particle, VertexConsumer vertices,
                                               Camera camera, float partialTick, Operation<Void> original) {
        float phase = particle instanceof SingleQuadParticle
                ? ((ParticleClock) particle).academy$particlePhase(partialTick) : partialTick;
        original.call(particle, vertices, camera, phase);
    }
}
