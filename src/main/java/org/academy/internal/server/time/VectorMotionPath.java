package org.academy.internal.server.time;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Rigid rotation around the first recorded point. No retiming or interpolation of pauses. */
record VectorMotionPath(Vec3 origin, float yaw, double cos, double sin) {
    private static final Direction.Axis[] AXES = Direction.Axis.values();

    static VectorMotionPath of(Vec3 origin, double degrees) {
        if (!Double.isFinite(degrees)) throw new IllegalArgumentException("Non-finite rotation");
        float angle = (float) (degrees % 360);
        double radians = Math.toRadians(angle);
        return new VectorMotionPath(origin, angle, Math.cos(radians), Math.sin(radians));
    }

    Vec3 rotate(Vec3 offset) {
        return new Vec3(offset.x * cos - offset.z * sin, offset.y, offset.x * sin + offset.z * cos);
    }

    TemporalMotion project(TemporalMotion frame) {
        return new TemporalMotion(frame.entityId(), origin.add(rotate(frame.position().subtract(origin))),
                rotate(frame.velocity()), frame.yaw() + yaw, frame.pitch(), frame.body() + yaw,
                frame.head() + yaw, frame.grounded(), frame.fallDistance());
    }

    /** Time of first contact along a continuous translation. Touching a floor allows parallel travel. */
    static double fraction(AABB box, Vec3 step, AABB obstacle) {
        double entry = 0;
        double exit = 1;
        for (var axis : AXES) {
            double low = obstacle.min(axis) - box.max(axis);
            double high = obstacle.max(axis) - box.min(axis);
            double speed = step.get(axis);
            if (Math.abs(speed) < 1.0e-10) {
                if (low >= -1.0e-8 || high <= 1.0e-8) return 1;
                continue;
            }
            entry = Math.max(entry, (speed > 0 ? low : high) / speed);
            exit = Math.min(exit, (speed > 0 ? high : low) / speed);
            if (exit <= entry) return 1;
        }
        return Math.max(0, entry - 1.0e-7);
    }
}
