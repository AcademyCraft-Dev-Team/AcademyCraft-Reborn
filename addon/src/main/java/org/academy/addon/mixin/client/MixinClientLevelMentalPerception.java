package org.academy.addon.mixin.client;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import org.academy.addon.client.mentalout.MentalIntrusionClientState;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelRenderer.class)
public abstract class MixinClientLevelMentalPerception {
    @Inject(method = "addParticleInternal(Lnet/minecraft/core/particles/ParticleOptions;ZZDDDDDD)Lnet/minecraft/client/particle/Particle;", at = @At("HEAD"), cancellable = true)
    private void academy$suppressDistortedAmbientParticle(
            ParticleOptions options,
            boolean ignoredForce,
            boolean ignoredDecreased,
            double x,
            double y,
            double z,
            double ignoredVelocityX,
            double ignoredVelocityY,
            double ignoredVelocityZ,
            CallbackInfoReturnable<@Nullable Particle> ci
    ) {
        var id = BuiltInRegistries.PARTICLE_TYPE.getKey(options.getType());
        if (id == null || isCombatParticle(id.getPath())) return;
        if (MentalIntrusionClientState.shouldSuppressAmbientAt(x, y, z, 1.5)) ci.setReturnValue(null);
    }

    private static boolean isCombatParticle(String path) {
        return path.contains("damage_indicator")
                || path.contains("crit")
                || path.contains("enchanted_hit")
                || path.contains("sweep_attack");
    }
}
