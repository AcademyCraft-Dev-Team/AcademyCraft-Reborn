package org.academy.api.server.ability.aeromanip;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;

/** Applies a paid airflow impulse in blocks per tick, clamped after vector addition. */
public final class AeromanipImpulse {
    private AeromanipImpulse() {
    }

    public static boolean apply(LivingEntity actor, Entity target, Vec3 delta, double speedLimit) {
        if (!(actor.level() instanceof ServerLevel level) || target.level() != level) return false;
        return applyChecked(actor, target, delta, speedLimit);
    }

    public static boolean applyProjected(ServerPlayer actor, Entity target,
            Vec3 delta, double speedLimit, ProgramProjection projection) {
        if (projection.requireEntity(actor) != target
                || !projection.permitsMovement(actor, target, target.position(), true)) return false;
        return applyChecked(actor, target, delta, speedLimit);
    }

    private static boolean applyChecked(LivingEntity actor, Entity target, Vec3 delta, double speedLimit) {
        if (!actor.isAlive() || !target.isAlive() || target.isRemoved()
                || !Double.isFinite(delta.lengthSqr()) || !Double.isFinite(speedLimit) || speedLimit <= 0
                || !EntityMotionGuard.canApplyMotionFrom(actor, target)) return false;
        var velocity = target.getDeltaMovement().add(delta);
        if (velocity.lengthSqr() > speedLimit * speedLimit) velocity = velocity.normalize().scale(speedLimit);
        var result = velocity;
        EntityMotionGuard.runWithMotionSource(actor, () -> target.setDeltaMovement(result));
        return true;
    }
}
