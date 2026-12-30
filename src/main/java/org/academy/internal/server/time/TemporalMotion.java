package org.academy.internal.server.time;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** Kinematics stay separate from discrete state; seeking never invokes tick or move. */
record TemporalMotion(int entityId, Vec3 position, Vec3 velocity, float yaw, float pitch,
                      float body, float head, boolean grounded, double fallDistance) {
    static TemporalMotion capture(Entity entity) {
        return capture(entity, entity.getId());
    }

    static TemporalMotion capture(Entity entity, int recordedId) {
        return new TemporalMotion(recordedId, entity.position(), entity.getDeltaMovement(),
                entity.getYRot(), entity.getXRot(),
                entity instanceof LivingEntity living ? living.yBodyRot : entity.getYRot(),
                entity.getYHeadRot(), entity.onGround(), entity.fallDistance);
    }

    boolean matches(Entity entity) {
        return position.equals(entity.position()) && velocity.equals(entity.getDeltaMovement())
                && yaw == entity.getYRot() && pitch == entity.getXRot()
                && body == (entity instanceof LivingEntity living ? living.yBodyRot : entity.getYRot())
                && head == entity.getYHeadRot() && grounded == entity.onGround() && fallDistance == entity.fallDistance;
    }

    TemporalMotion towards(TemporalMotion earlier, double fraction) {
        float t = (float) fraction;
        return new TemporalMotion(entityId, position.lerp(earlier.position, fraction),
                velocity.lerp(earlier.velocity, fraction), Mth.rotLerp(t, yaw, earlier.yaw),
                Mth.lerp(t, pitch, earlier.pitch), Mth.rotLerp(t, body, earlier.body),
                Mth.rotLerp(t, head, earlier.head), grounded && earlier.grounded,
                Mth.lerp(fraction, fallDistance, earlier.fallDistance));
    }

    boolean apply(ServerLevel level, Entity entity) {
        return apply(level, entity, entity.getId());
    }

    boolean apply(ServerLevel level, Entity entity, int recordedId) {
        if (recordedId != entityId || !Double.isFinite(position.lengthSqr())
                || !Double.isFinite(velocity.lengthSqr()) || !Float.isFinite(yaw) || !Float.isFinite(pitch)
                || !Float.isFinite(head) || !Float.isFinite(body) || !Double.isFinite(fallDistance)) return false;
        var pos = BlockPos.containing(position);
        if (!level.isInWorldBounds(pos) || !hasChunkAt(level, pos) || !level.getWorldBorder().isWithinBounds(pos)
                || EntityMotionGuard.shouldBlockPositionSnap(entity)) return false;
        if (entity instanceof LivingEntity && !entity.noPhysics && !entity.position().equals(position)
                && !level.noCollision(entity, entity.getBoundingBox().move(position.subtract(entity.position())))) {
            return false;
        }
        entity.snapTo(position, yaw, pitch);
        if (entity.position().distanceToSqr(position) > 1.0e-8) return false;
        entity.setDeltaMovement(velocity);
        entity.setOnGround(grounded);
        entity.fallDistance = fallDistance;
        if (entity instanceof LivingEntity living) {
            living.yBodyRot = living.yBodyRotO = body;
            living.yHeadRot = living.yHeadRotO = head;
        }
        if (entity instanceof ServerPlayer player && player.connection != null) {
            player.connection.resetPosition();
            level.getChunkSource().move(player);
        }
        return true;
    }
}
