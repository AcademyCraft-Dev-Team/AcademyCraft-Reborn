package org.academy.mixin.common.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.server.time.TemporalEntityTracking;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "io.github.manasmods.tensura.entity.projectile.TensuraFlyingProjectile", remap = false)
public abstract class MixinTensuraFlyingProjectileTemporal {
    @ModifyExpressionValue(method = "tickHandler", at = @At(value = "INVOKE",
            target = "Lio/github/manasmods/tensura/entity/projectile/TensuraFlyingProjectile;getDeltaMovement()Lnet/minecraft/world/phys/Vec3;"),
            require = 0)
    private Vec3 academy$clipTensuraCollisionMotion(Vec3 motion) {
        return TemporalEntityTracking.clipMotion((Entity) (Object) this, motion);
    }

    @ModifyArg(method = "updateMovement", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;add(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"),
            require = 0)
    private Vec3 academy$clipTensuraPositionMotion(Vec3 motion) {
        return TemporalEntityTracking.clipMotion((Entity) (Object) this, motion);
    }

    @Inject(method = "tickHandler", at = @At("RETURN"), require = 0)
    private void academy$captureTensuraStop(CallbackInfo ci) {
        TemporalEntityTracking.afterMove((Entity) (Object) this);
    }
}
