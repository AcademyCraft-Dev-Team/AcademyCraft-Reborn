package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import org.academy.internal.common.ability.accelerator.space.VectorFlightGate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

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

    @ModifyArgs(method = "tick", at = @At(value = "INVOKE", target = "setPos(DDD)V"))
    private void academy$remainingMotion(Args args, @Share("spaceFlight") LocalRef<VectorFlightGate.Flight> shared) {
        if (shared.get() == null) return;
        var target = shared.get().moveTarget(args.get(0), args.get(1), args.get(2));
        args.setAll(target.x, target.y, target.z);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void academy$afterSpaceFlight(CallbackInfo ignoredCi,
                                         @Share("spaceFlight") LocalRef<VectorFlightGate.Flight> shared) {
        if (shared.get() != null) shared.get().finish();
    }
}
