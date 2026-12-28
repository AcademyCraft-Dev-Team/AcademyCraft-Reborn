package org.academy.api.common.ability.electromaster;

import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.LegacyMotionUnits;
import org.academy.api.common.structure.StructurePhysicsControl;
import org.academy.api.common.structure.StructurePhysicsControls;
import org.academy.api.common.structure.StructureMotionState;
import org.academy.api.common.structure.StructureDynamics;

public final class MagneticStructureControl {

    public static final double PHYSICS_STEP_SECONDS = 0.05;

    public static final int TRACTION_LEASE_TICKS = 20;

    public static final int BASE_MASS_BUDGET = 128;

    private MagneticStructureControl() {}

    public static int massBudget(int milestone) {
        return BASE_MASS_BUDGET << Math.clamp(milestone, 0, 2);
    }

    public static double magneticParticipation(int magneticCells, int totalCells) {
        if (totalCells <= 0) return 1.0;
        return Math.clamp((double) Math.max(0, magneticCells) / totalCells, 0.0, 1.0);
    }

    public static Vec3 pullForce(Vec3 currentVelocityPerSecond, Vec3 origin, Vec3 target,
                                 Vec3 fallbackDirection, double maxSpeedPerTick, double stopDistance,
                                 double mass) {
        return pullForce(currentVelocityPerSecond, origin, target, fallbackDirection,
                maxSpeedPerTick, stopDistance, mass, 1.0);
    }

    public static Vec3 pullForce(Vec3 currentVelocityPerSecond, Vec3 origin, Vec3 target,
                                 Vec3 fallbackDirection, double maxSpeedPerTick, double stopDistance,
                                 double mass, double participation) {
        requireMass(mass);
        var desiredPerTick = calculatePullVelocity(
                LegacyMotionUnits.velocityPerTick(currentVelocityPerSecond),
                origin, target, fallbackDirection, maxSpeedPerTick, stopDistance);
        var force = LegacyMotionUnits.velocityPerSecond(desiredPerTick)
                .subtract(currentVelocityPerSecond)
                .scale(mass / PHYSICS_STEP_SECONDS);
        var limit = StructurePhysicsControl.MAX_FORCE - 1.0e-6;
        var length = force.length();
        if (length > limit) force = force.scale(limit / length);
        var bounded = Math.clamp(participation, 0.0, 1.0);
        return bounded >= 1.0 ? force : force.scale(bounded);
    }

    public static Vec3 pullForce(StructureMotionState motion, Vec3 localPoint, Vec3 target,
                                 Vec3 fallbackDirection, double maxSpeedPerTick, double stopDistance,
                                 double participation) {
        return pullForce(StructurePhysicsControls.pointVelocity(localPoint, motion),
                motion.pose().localToWorldPoint(localPoint), target, fallbackDirection,
                maxSpeedPerTick, stopDistance, motion.mass(), participation);
    }

    public static Vec3 pullForce(StructureDynamics.State motion, Vec3 localPoint, Vec3 target,
                                 Vec3 fallbackDirection, double maxSpeedPerTick, double stopDistance,
                                 double participation) {
        var velocity = motion.pose().surfaceVelocity(localPoint, motion.localCenterOfMass(),
                motion.linearVelocity(), motion.angularVelocity());
        return pullForce(velocity, motion.pose().localToWorldPoint(localPoint), target, fallbackDirection,
                maxSpeedPerTick, stopDistance, motion.mass(), participation);
    }

    public static Vec3 calculatePullVelocity(Vec3 currentVelocity, Vec3 origin, Vec3 target,
                                             Vec3 fallbackDirection, double maxSpeed, double stopDistance) {
        if (isNonFinite(currentVelocity) || isNonFinite(origin) || isNonFinite(target) || isNonFinite(fallbackDirection)) {
            return Vec3.ZERO;
        }
        var direction = target.subtract(origin);
        var distance = direction.length();
        if (!Double.isFinite(distance)) return Vec3.ZERO;
        if (distance <= stopDistance) return currentVelocity.scale(0.25);
        if (distance <= 1.0e-6) direction = fallbackDirection;
        if (direction.lengthSqr() <= 1.0e-6) return Vec3.ZERO;
        var speed = Math.clamp((distance - stopDistance) * 0.22, 0.12, maxSpeed);
        var desired = direction.normalize().scale(speed);
        var velocity = currentVelocity.scale(0.2).add(desired.scale(0.8));
        var length = velocity.length();
        return length > maxSpeed ? velocity.scale(maxSpeed / length) : velocity;
    }


    private static boolean isNonFinite(Vec3 value) {
        return !Double.isFinite(value.x)
                || !Double.isFinite(value.y) || !Double.isFinite(value.z);
    }

    private static void requireMass(double value) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException("Body mass must be finite and positive");
        }
    }
}
