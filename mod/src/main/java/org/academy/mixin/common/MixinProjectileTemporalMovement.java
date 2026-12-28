package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.server.time.TemporalEntityTracking;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ThrowableProjectile.class, AbstractHurtingProjectile.class})
public abstract class MixinProjectileTemporalMovement {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;add(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 academy$clipUnobstructedMotion(Vec3 position, Vec3 motion, Operation<Vec3> original) {
        return original.call(position, TemporalEntityTracking.clipMotion(Entity.class.cast(this), motion));
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void academy$captureTemporalProjectile(CallbackInfo ignoredCi) {
        TemporalEntityTracking.afterMove(Entity.class.cast(this));
    }
}
