package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.accelerator.space.VectorFlightGate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Predicate;

@Mixin({ThrowableProjectile.class, AbstractHurtingProjectile.class})
public abstract class MixinVectorSpaceProjectile {
    @Group(name = "academySpaceTrace", min = 1, max = 1)
    @WrapOperation(method = "tick", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getHitResultOnMoveVector(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Lnet/minecraft/world/phys/HitResult;"))
    private HitResult academy$routeThrown(Entity source, Predicate<Entity> filter, Operation<HitResult> original,
                                           @Share("spaceFlight") LocalRef<VectorFlightGate.Flight> shared) {
        var hit = original.call(source, filter);
        var flight = VectorFlightGate.cross((Projectile) source, hit, null, null);
        if (flight == null) return hit;
        shared.set(flight);
        return flight.trace(() -> original.call(source, filter));
    }

    @Group(name = "academySpaceTrace", min = 1, max = 1)
    @WrapOperation(method = "tick", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getHitResultOnMoveVector(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;Lnet/minecraft/world/level/ClipContext$Block;)Lnet/minecraft/world/phys/HitResult;"))
    private HitResult academy$routeHurting(Entity source, Predicate<Entity> filter, ClipContext.Block block,
                                            Operation<HitResult> original,
                                            @Share("spaceFlight") LocalRef<VectorFlightGate.Flight> shared) {
        var hit = original.call(source, filter, block);
        var flight = VectorFlightGate.cross((Projectile) source, hit, null, null);
        if (flight == null) return hit;
        shared.set(flight);
        return flight.trace(() -> original.call(source, filter, block));
    }

    @ModifyExpressionValue(method = "tick", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/projectile/ThrowableProjectile;getDeltaMovement()Lnet/minecraft/world/phys/Vec3;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/projectile/hurtingprojectile/AbstractHurtingProjectile;getDeltaMovement()Lnet/minecraft/world/phys/Vec3;")
    })
    private Vec3 academy$remainingMotion(Vec3 motion, @Share("spaceFlight") LocalRef<VectorFlightGate.Flight> shared) {
        return shared.get() == null ? motion : shared.get().remainder();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void academy$afterSpaceFlight(CallbackInfo ignoredCi,
                                         @Share("spaceFlight") LocalRef<VectorFlightGate.Flight> shared) {
        if (shared.get() != null) shared.get().finish();
    }
}
