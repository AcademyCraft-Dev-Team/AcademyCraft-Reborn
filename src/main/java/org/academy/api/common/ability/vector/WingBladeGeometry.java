package org.academy.api.common.ability.vector;

import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;

/** Pure trajectories shared by authoritative wing attacks and their client effects. */
public final class WingBladeGeometry {
    public static final int BLADE_COUNT = 4;
    public static final int SLASH_TICKS = 16;
    public static final int DASH_TICKS = 8;
    public static final double SLASH_RANGE = 32;
    public static final double SLASH_ARC_DEGREES = 120;
    public static final double DASH_DISTANCE = 24;
    public static final double BLADE_RADIUS = 1.25;
    public static final int SWEEP_SAMPLES_PER_TICK = 16;

    private WingBladeGeometry() {}

    public static Vec3 slashPoint(Vec3 origin, Vec3 direction, int blade, double progress, double range) {
        if (blade < 0 || blade >= BLADE_COUNT) throw new IllegalArgumentException("blade");
        var forward = normalized(direction);
        var right = right(forward);
        var p = progress(progress);
        // Four adjacent sectors cover the fan once, preserving per-blade damage and deduplication.
        var yaw = Math.toRadians(-SLASH_ARC_DEGREES / 2 + (blade + p) * SLASH_ARC_DEGREES / BLADE_COUNT);
        var heading = forward.scale(Math.cos(yaw)).add(right.scale(Math.sin(yaw)));
        return origin.add(heading.scale(distance(range)));
    }

    /** Tests a thick radial blade after its endpoint has been clipped against terrain. */
    public static boolean intersectsBlade(AABB target, Vec3 root, Vec3 clippedTip, double radius) {
        if (!Double.isFinite(radius) || radius < 0) throw new IllegalArgumentException("radius");
        var expanded = target.inflate(radius);
        return expanded.contains(root) || expanded.clip(root, clippedTip).isPresent();
    }

    public static Vec3 dashPoint(Vec3 origin, Vec3 direction, double progress, double distance) {
        var forward = normalized(direction);
        var p = progress(progress);
        return origin.add(forward.scale(distance(distance) * p))
                .add(right(forward).scale(Math.sin(Math.PI * p) * Math.min(3, distance * 0.125)));
    }

    private static Vec3 normalized(Vec3 direction) {
        if (!Double.isFinite(direction.lengthSqr()) || direction.lengthSqr() < 1.0E-8)
            throw new IllegalArgumentException("direction");
        return direction.normalize();
    }

    private static Vec3 right(Vec3 forward) {
        var right = new Vec3(-forward.z, 0, forward.x);
        return right.lengthSqr() < 1.0E-8 ? new Vec3(1, 0, 0) : right.normalize();
    }

    private static double progress(double progress) {
        if (!Double.isFinite(progress)) throw new IllegalArgumentException("progress");
        return Math.clamp(progress, 0, 1);
    }

    private static double distance(double distance) {
        if (!Double.isFinite(distance) || distance <= 0) throw new IllegalArgumentException("distance");
        return distance;
    }
}
