package org.academy.internal.common.ability.accelerator.space;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.vector.EffectOperation;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects.ProjectileMove;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects.TranslationReason;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.ability.vector.VectorOperationService;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorAttackAttributionResolver;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileRedirects;
import org.academy.internal.common.ability.program.OwnedProjectileLaunches;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.mixin.common.AbstractArrowVectorAccessor;
import org.jspecify.annotations.Nullable;

import java.util.Locale;

import static org.academy.api.server.ability.accelerator.VectorSpaceEffects.TranslationReason.*;

/** One-shot edits of native flight, without taking over guidance, payload, pierce state or lifetime. */
final class VectorProjectileFlight {
    private VectorProjectileFlight() {}

    static boolean moving(Vec3 velocity) {
        double speedSquared = velocity.lengthSqr();
        return speedSquared > 1.0e-9 && speedSquared <= 128 * 128;
    }

    static boolean originalFlight(LivingEntity owner, Projectile shot) {
        return !shot.isRemoved() && !shot.isPassenger() && !shot.isVehicle() && !shot.noPhysics
                && (!(shot instanceof AbstractArrow arrow) || !arrow.isNoPhysics()
                && !((AbstractArrowVectorAccessor) arrow).academy$isInGround())
                && shot.getOwner() == owner && !VectorProjectileRedirects.isRedirected(shot)
                && owner.getUUID().equals(VectorAttackAttributionResolver.originalProjectileOwnerId(shot));
    }

    static boolean unsupported(LivingEntity owner, Projectile shot) {
        if (!originalFlight(owner, shot)) return true;
        // Custom providers can replace steering or collision; only native flight accepts a raw write.
        var descriptor = VectorOperationService.describe(shot);
        return !descriptor.providerId().equals(AcademyCraft.academy("standard_projectile"))
                || !descriptor.supports(EffectOperation.REDIRECT_EXISTING);
    }

    static TranslationReason admit(LivingEntity owner, Projectile shot) {
        if (owner == null || shot == null || !(owner.level() instanceof ServerLevel home)) return INVALID_TARGET;
        var binding = PrecisionTarget.current(owner);
        var level = binding == null ? home : binding.level();
        if (!level.getServer().isSameThread() || !VectorSpaceRuntime.live(owner, home)
                || shot.level() != level || !shot.isAlive() || level.getEntity(shot.getUUID()) != shot
                || !moving(shot.getDeltaMovement()) || unsupported(owner, shot)) return INVALID_TARGET;
        if (binding == null ? !(owner.distanceToSqr(shot) <= 24 * 24)
                : binding.entity() != shot || !binding.valid()) return OUT_OF_RANGE;
        if (!ProgramProjection.loadedArea(level, shot.getBoundingBox())) return UNLOADED;
        if (!level.isPositionEntityTicking(shot.blockPosition())) {
            if (!OwnedProjectileLaunches.launchedThisTick(shot)
                    || !level.areEntitiesLoaded(shot.chunkPosition().pack())) return UNLOADED;
        }
        if (!VectorSpaceRuntime.permitted(level, owner, shot.position())) return PROTECTED;
        if (EntityMotionGuard.wouldBlockTeleportFrom(owner, shot)) return IMMUNE;
        return OK;
    }

    static ProjectileMove path(Vec3 start, Vec3 velocity, @Nullable Vec3 exit, @Nullable Vec3 direction) {
        if (!moving(velocity) || !Double.isFinite(start.lengthSqr())) return failure(INVALID_TARGET);
        if (exit == null && direction == null) return failure(INVALID_OFFSET);
        if (exit != null) {
            double distance = exit.distanceToSqr(start);
            if (!Double.isFinite(distance) || distance < 1.0e-8) return failure(INVALID_OFFSET);
            if (distance > 16 * 16 + 4 * Math.ulp(256.0)) return failure(OUT_OF_RANGE);
        }
        if (direction != null) {
            if (!Double.isFinite(direction.lengthSqr()) || direction.lengthSqr() < 1.0e-12) {
                return failure(INVALID_OFFSET);
            }
            velocity = direction.scale(velocity.length() / direction.length());
        }
        return new ProjectileMove(true, "ok", exit == null ? start : exit, velocity);
    }

    static ProjectileMove direct(AbilityActorContext actor, Projectile shot, @Nullable Vec3 exit,
                                 @Nullable Vec3 direction, boolean execute) {
        var owner = actor.subject();
        var reason = admit(owner, shot);
        if (reason != OK) return failure(reason);
        var binding = PrecisionTarget.current(owner);
        var level = binding == null ? actor.level() : binding.level();
        if (VectorFlightGate.crossed(level, shot)) return failure(BLOCKED);
        var result = path(shot.position(), shot.getDeltaMovement(), exit, direction);
        if (!result.success()) return result;
        if (exit != null) {
            reason = binding == null ? VectorSpaceRuntime.checkPlacement(level, owner, exit)
                    : binding.permits(exit) && VectorSpaceRuntime.permitted(level, owner, exit) ? OK : PROTECTED;
            if (reason != OK) return failure(reason);
            if (!level.isPositionEntityTicking(BlockPos.containing(exit))) return failure(UNLOADED);
        }
        var box = shot.getBoundingBox().move(result.position().subtract(shot.position()));
        if (!ProgramProjection.loadedArea(level, box.expandTowards(result.velocity()).inflate(1))) {
            return failure(UNLOADED);
        }
        if (!level.noCollision(shot, box)) return failure(BLOCKED);
        if (!execute) return result;
        if (VectorFlightGate.apply(level, owner, shot, result.position(), result.velocity())) {
            return new ProjectileMove(true, "ok", shot.position(), shot.getDeltaMovement());
        }
        return failure(BLOCKED);
    }

    private static ProjectileMove failure(TranslationReason reason) {
        return new ProjectileMove(false, reason.name().toLowerCase(Locale.ROOT), Vec3.ZERO, Vec3.ZERO);
    }
}
