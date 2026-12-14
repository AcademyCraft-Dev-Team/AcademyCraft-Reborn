package org.academy.internal.common.ability.mentalout.targeting;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.entitycontrol.ControlDestination;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.internal.common.entitycontrol.MultipartEntityTargeting;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.jspecify.annotations.Nullable;

public final class MentaloutTargeting {
    static final double MAX_RANGE = 16.0;
    public static final double MAX_SIGHT_RANGE = 64.0;
    public static final double PROFICIENCY_MAX_SIGHT_RANGE = 80.0;

    private MentaloutTargeting() {
    }

    static LivingEntity findLookedAtLiving(ServerPlayer player) {
        return findLookedAtLiving(player, MAX_RANGE);
    }

    public static LivingEntity findLookedAtLiving(ServerPlayer player, double range) {
        return findLookedAtLiving(player, range, MAX_RANGE, false);
    }

    public static LivingEntity findPrecisionLookedAtLiving(ServerPlayer player) {
        var range = ProgramReach.query(player).playerRadius();
        return findLookedAtLiving(player, range, range, true);
    }

    public static LivingEntity findLookedAtLivingExtended(ServerPlayer player, double range) {
        return findLookedAtLiving(player, range, PROFICIENCY_MAX_SIGHT_RANGE, false);
    }

    /** Validates a target against the same extended range used by target misidentification. */
    public static boolean isValidExtendedTarget(
            ServerPlayer player,
            LivingEntity target,
            double range
    ) {
        return isValidTarget(player, target, range, PROFICIENCY_MAX_SIGHT_RANGE);
    }

    private static LivingEntity findLookedAtLiving(
            ServerPlayer player,
            double range,
            double maximumRange,
            boolean skipPvpProtectedPlayers
    ) {
        range = Math.clamp(Double.isFinite(range) ? range : maximumRange, 1.0, maximumRange);
        var level = player.level();
        var eye = player.getEyePosition();
        var look = player.getLookAngle();
        if (look.lengthSqr() <= 1.0e-6) return null;

        var end = eye.add(look.normalize().scale(range));
        var entityRayEnd = skipPvpProtectedPlayers
                ? WorldBlockTargets.clip(player, eye, end, ClipContext.Block.COLLIDER).position()
                : level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getLocation();
        var entityHit = ProjectileUtil.getEntityHitResult(
                level,
                player,
                eye,
                entityRayEnd,
                new AABB(eye, entityRayEnd).inflate(1.0),
                entity -> isTargetableHitEntity(
                        player, entity, skipPvpProtectedPlayers ? player : null),
                0.3f
        );
        var living = entityHit == null
                ? null
                : MultipartEntityTargeting.resolveLiving(entityHit.getEntity());
        if (living == null) return null;
        return isValidTarget(player, living, range, maximumRange) ? living : null;
    }

    static boolean isValidTarget(ServerPlayer player, LivingEntity target) {
        return isValidTarget(player, target, MAX_RANGE);
    }

    public static @Nullable ControlDestination findSightDestination(LivingEntity observer, double range) {
        return findSightDestination(observer, range, null);
    }

    public static @Nullable ControlDestination findPrecisionSightDestination(
            ServerPlayer player,
            LivingEntity observer,
            double range
    ) {
        return findSightDestination(observer, range, player);
    }

    private static @Nullable ControlDestination findSightDestination(
            LivingEntity observer,
            double range,
            @Nullable ServerPlayer pvpActor
    ) {
        if (observer == null || !observer.isAlive() || observer.isRemoved()) return null;
        var maximum = pvpActor == null ? PROFICIENCY_MAX_SIGHT_RANGE : ProgramReach.query(pvpActor).resolve().maximumRadius();
        range = Math.clamp(Double.isFinite(range) ? range : maximum, 1.0, maximum);
        var level = observer.level();
        var eye = observer.getEyePosition();
        var look = observer.getLookAngle();
        if (look.lengthSqr() <= 1.0e-6) return null;

        var end = pvpActor == null ? eye.add(look.normalize().scale(range))
                : ProgramReach.query(pvpActor).resolve().rayEnd(eye, look.normalize(), range);
        Vec3 entityRayEnd;
        Vec3 destination;
        if (pvpActor == null) {
            var hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, observer));
            entityRayEnd = hit.getLocation();
            destination = hit.getType() == HitResult.Type.BLOCK
                    ? Vec3.atBottomCenterOf(hit.getBlockPos().relative(hit.getDirection())) : null;
        } else {
            var hit = WorldBlockTargets.clip(observer, eye, end, ClipContext.Block.COLLIDER);
            entityRayEnd = hit.position();
            destination = hit.terrainBlock() != null && hit.normal() != null
                    ? Vec3.atBottomCenterOf(hit.terrainBlock()).add(hit.normal()) : null;
        }
        var entityHit = ProjectileUtil.getEntityHitResult(
                level,
                observer,
                eye,
                entityRayEnd,
                new AABB(eye, entityRayEnd).inflate(1.0),
                entity -> isTargetableHitEntity(observer, entity, pvpActor),
                0.3f
        );
        var living = entityHit == null
                ? null
                : MultipartEntityTargeting.resolveLiving(entityHit.getEntity());
        if (living != null) {
            return new ControlDestination.Entity(living.getUUID());
        }
        return destination == null ? null : new ControlDestination.Position(level.dimension().identifier(), destination);
    }

    private static boolean isTargetableHitEntity(
            LivingEntity observer,
            Entity hitEntity,
            @Nullable ServerPlayer pvpActor
    ) {
        var living = MultipartEntityTargeting.resolveLiving(hitEntity);
        return living != null
                && living != observer
                && living.isAlive()
                && !living.isRemoved()
                && hitEntity.isPickable()
                && !living.isSpectator()
                && (pvpActor == null || !PvpSetting.shouldPrevent(pvpActor, living));
    }

    public static boolean isValidTarget(ServerPlayer player, LivingEntity target, double range) {
        return isValidTarget(player, target, range, MAX_RANGE);
    }

    private static boolean isValidTarget(
            ServerPlayer player,
            LivingEntity target,
            double range,
            double maximumRange
    ) {
        range = Math.clamp(Double.isFinite(range) ? range : maximumRange, 1.0, maximumRange);
        return target != player
                && target.isAlive()
                && !target.isRemoved()
                && target.level() == player.level()
                && target.getBoundingBox().distanceToSqr(player.getEyePosition()) <= range * range;
    }
}
