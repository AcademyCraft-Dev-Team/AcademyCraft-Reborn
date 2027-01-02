package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.client.sublevel.SubLevelPrediction;
import org.academy.internal.common.sublevel.SubLevelInteractionSpace;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LevelRenderer.class)
abstract class MixinSubLevelParticles {
    @WrapMethod(method = "addParticle(Lnet/minecraft/core/particles/ParticleOptions;ZZDDDDDD)V")
    private void academy$particle(ParticleOptions particle, boolean override, boolean always, double x, double y, double z,
                                  double dx, double dy, double dz, Operation<Void> original) {
        if (SubLevelInteractionSpace.current() instanceof SubLevelPrediction prediction && prediction.owns(Minecraft.getInstance().level)) {
            var point = prediction.world(new Vec3(x, y, z));
            var speed = prediction.direction(new Vec3(dx, dy, dz));
            original.call(particle, override, always, point.x, point.y, point.z, speed.x, speed.y, speed.z);
        } else original.call(particle, override, always, x, y, z, dx, dy, dz);
    }
}
