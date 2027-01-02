package org.academy.api.common.ability.aeromanip;

import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramPowerScale;
import org.academy.api.common.structure.LegacyMotionUnits;
import org.academy.api.common.structure.StructurePhysicsControl;
import org.jspecify.annotations.Nullable;

import java.util.List;

public final class JetStructureControl {

    public static final double BASE_THRUST_PER_TICK = 0.48;

    public static final double MILESTONE_THRUST_SCALE = 1.25;

    public static final double CONTROLLED_SPEED_PER_TICK = 3.0;

    public static final double STANDARD_SPEED_PER_TICK = 6.0;

    public static final double MAXIMUM_SPEED_PER_TICK = 8.0;

    public static final double PHYSICS_STEP_SECONDS = 0.05;

    private JetStructureControl() {
    }

    public static double milestoneScale(int milestone) {
        return milestone >= 3 ? MILESTONE_THRUST_SCALE : 1.0;
    }

    public static double maximumSpeed(float power) {
        return LegacyMotionUnits.velocityPerSecond(ProgramPowerScale.interpolate(
                power, CONTROLLED_SPEED_PER_TICK, STANDARD_SPEED_PER_TICK, MAXIMUM_SPEED_PER_TICK));
    }

    public static double thrustForceMagnitude(double mass, float power, int milestone) {
        requireMass(mass);
        var legacyThrust = BASE_THRUST_PER_TICK
                * ProgramPowerScale.effectMultiplier(power) * milestoneScale(milestone);
        var force = LegacyMotionUnits.accelerationPerSecondSquared(legacyThrust) * mass;
        return Math.min(force, StructurePhysicsControl.MAX_FORCE);
    }

    public static Vec3 thrustForce(Vec3 thrustDirection, double mass, float power, int milestone) {
        if (!finiteNonZero(thrustDirection)) {
            throw new IllegalArgumentException("Jet thrust direction must be finite and non-zero");
        }
        return thrustDirection.normalize().scale(thrustForceMagnitude(mass, power, milestone));
    }

    public static Vec3 combinedThrustForce(
            @Nullable List<Vec3> thrustDirections,
            double mass,
            float power,
            int milestone
    ) {
        var magnitude = thrustForceMagnitude(mass, power, milestone);
        if (thrustDirections == null || thrustDirections.isEmpty()) return Vec3.ZERO;
        var active = 0;
        for (var direction : thrustDirections) {
            if (finiteNonZero(direction)) active++;
        }
        if (active == 0) return Vec3.ZERO;
        var share = magnitude / active;
        var total = Vec3.ZERO;
        for (var direction : thrustDirections) {
            if (!finiteNonZero(direction)) continue;
            total = total.add(direction.normalize().scale(share));
        }
        return total;
    }

    public static Vec3 limitedCombinedThrustForce(
            List<Vec3> thrustDirections,
            Vec3 velocityPerSecond,
            double mass,
            float power,
            int milestone
    ) {
        requireMass(mass);
        requireFiniteVelocity(velocityPerSecond);
        var force = combinedThrustForce(thrustDirections, mass, power, milestone);
        return limitToCeiling(force, velocityPerSecond, mass, power);
    }

    public static ThrustGroup thrustGroup(
            @Nullable List<ThrustAnchor> anchors,
            Vec3 centerOfMass,
            double mass,
            float power,
            int milestone
    ) {
        requireMass(mass);
        if (centerOfMass == null
                || !Double.isFinite(centerOfMass.x)
                || !Double.isFinite(centerOfMass.y)
                || !Double.isFinite(centerOfMass.z)) {
            throw new IllegalArgumentException("Jet center of mass must be finite");
        }
        var directions = anchors == null
                ? List.<Vec3>of()
                : anchors.stream().map(ThrustAnchor::direction).toList();
        var totalForce = combinedThrustForce(directions, mass, power, milestone);
        var totalTorque = Vec3.ZERO;
        if (anchors != null) {
            var active = 0;
            for (var anchor : anchors) {
                if (anchor != null && finiteNonZero(anchor.direction())) active++;
            }
            if (active > 0) {
                var share = thrustForceMagnitude(mass, power, milestone) / active;
                for (var anchor : anchors) {
                    if (anchor == null || !finiteNonZero(anchor.direction())
                            || !finite(anchor.point())) continue;
                    var force = anchor.direction().normalize().scale(share);
                    totalTorque = totalTorque.add(anchor.point().subtract(centerOfMass).cross(force));
                }
            }
        }
        return new ThrustGroup(totalForce, totalTorque);
    }

    public static Vec3 limitedThrustForce(
            Vec3 thrustDirection,
            Vec3 velocityPerSecond,
            double mass,
            float power,
            int milestone
    ) {
        requireMass(mass);
        requireFiniteVelocity(velocityPerSecond);
        var force = thrustForce(thrustDirection, mass, power, milestone);
        return limitToCeiling(force, velocityPerSecond, mass, power);
    }

    private static Vec3 limitToCeiling(
            Vec3 force,
            Vec3 velocityPerSecond,
            double mass,
            float power
    ) {
        var next = velocityPerSecond.add(force.scale(PHYSICS_STEP_SECONDS / mass));
        var maximum = maximumSpeed(power);
        if (next.lengthSqr() > maximum * maximum) {
            next = next.scale(maximum / next.length());
        }
        return next.subtract(velocityPerSecond).scale(mass / PHYSICS_STEP_SECONDS);
    }

    private static void requireMass(double value) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException("Body mass must be finite and positive");
        }
    }

    private static void requireFiniteVelocity(Vec3 velocity) {
        if (!finite(velocity)) {
            throw new IllegalArgumentException("Jet velocity must be finite");
        }
    }

    private static boolean finite(@Nullable Vec3 value) {
        return value != null
                && Double.isFinite(value.x)
                && Double.isFinite(value.y)
                && Double.isFinite(value.z);
    }

    private static boolean finiteNonZero(Vec3 value) {
        return finite(value) && value.lengthSqr() > 1.0e-8;
    }

    public record ThrustAnchor(Vec3 point, Vec3 direction) {
    }

    public record ThrustGroup(Vec3 totalForce, Vec3 totalTorque) {
    }
}
