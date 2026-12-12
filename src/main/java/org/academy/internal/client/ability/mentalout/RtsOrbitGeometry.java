package org.academy.internal.client.ability.mentalout;

import net.minecraft.world.phys.Vec3;

/** Off-axis orbit: the pivot stays at the center of the RTS viewport, not the entire window. */
public final class RtsOrbitGeometry {
    private RtsOrbitGeometry() {}

    static double zoom(double distance, double steps) {
        return Math.clamp(distance * Math.exp(steps * 0.15), 0.15, 16384);
    }

    static double approach(double current, double target, double seconds) {
        return target + (current - target) * Math.exp(-24 * seconds);
    }

    static Vec3 pan(float yaw, double forward, double right, double distance, double seconds) {
        var angle = Math.toRadians(yaw);
        var speed = Math.clamp(distance * 0.95, 3, 96) * seconds / Math.max(1, Math.hypot(forward, right));
        return new Vec3(-Math.sin(angle) * forward - Math.cos(angle) * right, 0,
                Math.cos(angle) * forward - Math.sin(angle) * right).scale(speed);
    }

    public static Vec3 centerRay(float pitch, float yaw, double rightOffset, double upOffset) {
        var forward = Vec3.directionFromRotation(pitch, yaw);
        var right = forward.cross(new Vec3(0, 1, 0)).normalize();
        var up = right.cross(forward).normalize();
        return forward.add(right.scale(rightOffset)).add(up.scale(upOffset)).normalize();
    }
    public static Vec3 cameraPosition(Vec3 pivot, double distance, float pitch, float yaw,
                                      double rightOffset, double upOffset) {
        return pivot.subtract(centerRay(pitch, yaw, rightOffset, upOffset).scale(distance));
    }
}
