package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileCollisionPolicy;
import org.academy.internal.server.time.TemporalEntityTracking;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Predicate;

/** Filters unsafe pairs even when a projectile overrides the base collision predicate. */
@Mixin(ProjectileUtil.class)
public abstract class MixinProjectileUtil {
    @WrapOperation(method = "getHitResultOnMoveVector", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getDeltaMovement()Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 academy$clipTemporalRay(Entity source, Operation<Vec3> original) {
        return TemporalEntityTracking.clipMotion(source, original.call(source));
    }

    @WrapOperation(method = {"getEntityHitResult*", "getManyEntityHitResult*"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> academy$filterUnsafeProjectilePeers(Level level, Entity source, AABB bounds,
                                                                   Predicate<Entity> filter, Operation<List<Entity>> original) {
        if (!(source instanceof Projectile projectile)) return original.call(level, source, bounds, filter);
        Predicate<Entity> safe = candidate -> !VectorProjectileCollisionPolicy.blocksUnsafeHit(projectile, candidate)
                && filter.test(candidate);
        return original.call(level, source, bounds, safe);
    }
}
