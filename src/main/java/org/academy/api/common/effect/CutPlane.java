package org.academy.api.common.effect;

import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/** A world-space cutting plane. Its normal is normalized once at the API boundary. */
public record CutPlane(Vec3 point, Vec3 normal) {
    /** Matches a horizontal local blade rotated from +Z onto the visual's forward axis. */
    public static CutPlane fromForwardRotation(Vec3 point, Vec3 forward) {
        if (!finite(forward) || forward.lengthSqr() < 1.0e-8 || !Double.isFinite(forward.lengthSqr())) {
            throw new IllegalArgumentException("Blade direction must be finite and nonzero");
        }
        var direction = forward.normalize();
        var up = new org.joml.Quaternionf().rotationTo(0, 0, 1,
                (float) direction.x, (float) direction.y, (float) direction.z)
                .transform(new org.joml.Vector3f(0, 1, 0));
        return new CutPlane(point, new Vec3(up.x, up.y, up.z));
    }

    public CutPlane {
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(normal, "normal");
        if (!finite(point) || !finite(normal)) {
            throw new IllegalArgumentException("Cut plane coordinates must be finite");
        }
        var length = Math.hypot(Math.hypot(normal.x, normal.y), normal.z);
        if (!Double.isFinite(length) || length < 1.0E-8) {
            throw new IllegalArgumentException("Cut plane normal must have a finite nonzero length");
        }
        normal = normal.scale(1.0 / length);
    }

    public double signedDistance(Vec3 position) {
        Objects.requireNonNull(position, "position");
        if (!finite(position)) throw new IllegalArgumentException("Position must be finite");
        return position.subtract(point).dot(normal);
    }

    private static boolean finite(Vec3 vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }
}
