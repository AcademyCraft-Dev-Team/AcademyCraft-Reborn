package org.academy.mixin.common;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.server.time.TemporalEntityTracking;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin({ThrowableProjectile.class, AbstractHurtingProjectile.class})
public abstract class MixinProjectileTemporalMovement {
    @ModifyArgs(method = "tick", at = @At(value = "INVOKE", target = "setPos(DDD)V"))
    private void academy$clipUnobstructedMotion(Args args) {
        var projectile = Entity.class.cast(this);
        var position = projectile.position();
        var motion = new Vec3(args.get(0), args.get(1), args.get(2)).subtract(position);
        var target = position.add(TemporalEntityTracking.clipMotion(projectile, motion));
        args.setAll(target.x, target.y, target.z);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void academy$captureTemporalProjectile(CallbackInfo ignoredCi) {
        TemporalEntityTracking.afterMove(Entity.class.cast(this));
    }
}
