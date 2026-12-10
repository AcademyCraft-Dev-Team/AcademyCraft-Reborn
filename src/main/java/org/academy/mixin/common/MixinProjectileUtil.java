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
import java.util.ArrayList;
import java.util.Collection;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.EntityHitResult;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.erosion.ZombieErosion;
import org.academy.internal.common.attachment.AttachmentTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;

/** Filters unsafe pairs even when a projectile overrides the base collision predicate. */
@Mixin(ProjectileUtil.class)
public abstract class MixinProjectileUtil {
    private static Predicate<Entity> academy$refine(Entity source, Predicate<Entity> original, Vec3 from, Vec3 to, List<EntityHitResult> refined) {
        double radius = org.academy.internal.common.erosion.ProjectileClearance.radius(source);
        return candidate -> {
            if (!original.test(candidate)) return false;
            if (candidate instanceof ErosionFragment fragment) {
                fragment.trace(from, to, radius).ifPresent(p -> refined.add(new EntityHitResult(fragment,p)));
                return false;
            }
            if (candidate instanceof Zombie zombie && zombie.hasData(AttachmentTypes.ZOMBIE_EROSION)) {
                ZombieErosion.trace(zombie,from,to,radius).ifPresent(p -> refined.add(new EntityHitResult(zombie,p)));
                return false;
            }
            if (candidate instanceof net.minecraft.world.entity.LivingEntity living) {
                var grid = living.getExistingDataOrNull(AttachmentTypes.LIVING_EROSION.get());
                if (grid != null) {
                    org.academy.internal.common.erosion.LivingErosion.trace(living, grid, from, to, radius)
                            .ifPresent(p -> refined.add(new EntityHitResult(living,p)));
                    return false;
                }
            }
            return true;
        };
    }

    @WrapMethod(method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;")
    private static EntityHitResult academy$nearestMaterial(Level level, Entity source, Vec3 from, Vec3 to, AABB bounds,
            Predicate<Entity> filter, float margin, Operation<EntityHitResult> original) {
        if (!(source instanceof Projectile)) return original.call(level, source, from, to, bounds, filter, margin);
        var refined = new ArrayList<EntityHitResult>();
        var nearest = original.call(level, source, from, to, bounds, academy$refine(source, filter, from, to, refined), margin);
        for (var hit : refined) if (nearest == null || from.distanceToSqr(hit.getLocation()) < from.distanceToSqr(nearest.getLocation())) nearest = hit;
        return nearest;
    }

    @WrapMethod(method = "getManyEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;FLnet/minecraft/world/level/ClipContext$Block;Z)Ljava/util/Collection;")
    private static Collection<EntityHitResult> academy$allMaterial(Level level, Entity source, Vec3 from, Vec3 to,
            AABB bounds, Predicate<Entity> filter, float margin, ClipContext.Block type, boolean includeFrom,
            Operation<Collection<EntityHitResult>> original) {
        if (!(source instanceof Projectile)) return original.call(level,source,from,to,bounds,filter,margin,type,includeFrom);
        var refined = new ArrayList<EntityHitResult>();
        var vanilla = original.call(level,source,from,to,bounds,academy$refine(source,filter,from,to,refined),margin,type,includeFrom);
        if (refined.isEmpty()) return vanilla;
        refined.addAll(vanilla);
        refined.sort(java.util.Comparator.comparingDouble(hit -> from.distanceToSqr(hit.getLocation())));
        return refined;
    }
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
