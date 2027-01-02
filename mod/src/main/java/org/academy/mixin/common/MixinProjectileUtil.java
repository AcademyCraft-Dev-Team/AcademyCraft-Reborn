package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.erosion.LivingErosion;
import org.academy.internal.common.erosion.ProjectileClearance;
import org.academy.internal.common.erosion.ZombieErosion;
import org.academy.internal.server.time.TemporalEntityTracking;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

@Mixin(ProjectileUtil.class)
public abstract class MixinProjectileUtil {
    private static Predicate<Entity> academy$refine(Entity source, Predicate<Entity> original, Vec3 from, Vec3 to, List<EntityHitResult> refined) {
        double radius = ProjectileClearance.radius(source);
        return candidate -> {
            if (candidate instanceof ErosionFragment || !original.test(candidate)) return false;
            if (candidate instanceof Zombie zombie && zombie.hasData(AttachmentTypes.ZOMBIE_EROSION)) {
                ZombieErosion.trace(zombie, from, to, radius).ifPresent(p -> refined.add(new EntityHitResult(zombie, p)));
                return false;
            }
            if (candidate instanceof LivingEntity living) {
                var grid = living.getExistingDataOrNull(AttachmentTypes.LIVING_EROSION.get());
                if (grid != null) {
                    LivingErosion.trace(living, grid, from, to, radius)
                            .ifPresent(p -> refined.add(new EntityHitResult(living, p)));
                    return false;
                }
            }
            return true;
        };
    }

    @WrapMethod(method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;")
    private static @Nullable EntityHitResult academy$nearestMaterial(Level level, Entity source, Vec3 from, Vec3 to, AABB bounds,
                                                                     Predicate<Entity> filter, float margin, Operation<@Nullable EntityHitResult> original) {
        if (!(source instanceof Projectile)) return original.call(level, source, from, to, bounds, filter, margin);
        var refined = new ArrayList<EntityHitResult>();
        var nearest = original.call(level, source, from, to, bounds, academy$refine(source, filter, from, to, refined), margin);
        for (var hit : refined)
            if (nearest == null || from.distanceToSqr(hit.getLocation()) < from.distanceToSqr(nearest.getLocation()))
                nearest = hit;
        return nearest;
    }

    @WrapMethod(method = "getManyEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;FLnet/minecraft/world/level/ClipContext$Block;ZZ)Ljava/util/Collection;")
    private static Collection<EntityHitResult> academy$allMaterial(Level level, Entity source, Vec3 from, Vec3 to,
                                                                   AABB bounds, Predicate<Entity> filter, float margin, ClipContext.Block type, boolean includeFrom, boolean checkBlocks,
                                                                   Operation<Collection<EntityHitResult>> original) {
        if (!(source instanceof Projectile))
            return original.call(level, source, from, to, bounds, filter, margin, type, includeFrom, checkBlocks);
        var refined = new ArrayList<EntityHitResult>();
        var vanilla = original.call(level, source, from, to, bounds, academy$refine(source, filter, from, to, refined), margin, type, includeFrom, checkBlocks);
        if (refined.isEmpty()) return vanilla;
        refined.addAll(vanilla);
        refined.sort(Comparator.comparingDouble(hit -> from.distanceToSqr(hit.getLocation())));
        return refined;
    }

    @WrapOperation(method = "getHitResultOnMoveVector", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getDeltaMovement()Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 academy$clipTemporalRay(Entity source, Operation<Vec3> original) {
        return TemporalEntityTracking.clipMotion(source, original.call(source));
    }

}
