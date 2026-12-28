package org.academy.api.common.effect;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Objects;

/** A world-space cutting plane. Its normal is normalized once at the API boundary. */
public record CutPlane(Vec3 point, Vec3 normal) {
    /** Matches a horizontal local blade rotated from +Z onto the visual's forward axis. */
    public static CutPlane fromForwardRotation(Vec3 point, Vec3 forward) {
        return fromForwardAndRoll(point, forward, 0.0f);
    }

    /** Rolls the blade around its local forward axis before rotating it into world space. */
    public static CutPlane fromForwardAndRoll(Vec3 point, Vec3 forward, float rollRadians) {
        if (isNonFinite(forward)) {
            throw new IllegalArgumentException("Blade direction must be finite and nonzero");
        }
        double max = Math.max(Math.abs(forward.x), Math.max(Math.abs(forward.y), Math.abs(forward.z)));
        if (max == 0) throw new IllegalArgumentException("Blade direction must be finite and nonzero");
        if (!Float.isFinite(rollRadians)) throw new IllegalArgumentException("Blade roll must be finite");
        double lengthSquared = forward.lengthSqr();
        var direction = lengthSquared >= 1.0e-8 && Double.isFinite(lengthSquared) ? forward.normalize()
                : new Vec3(forward.x / max, forward.y / max, forward.z / max).normalize();
        var rotation = new Quaternionf().rotationTo(0, 0, 1,
                (float) direction.x, (float) direction.y, (float) direction.z);
        if (rollRadians != 0.0f) rotation.rotateZ(rollRadians);
        var up = rotation.transform(new Vector3f(0, 1, 0));
        return new CutPlane(point, new Vec3(up.x, up.y, up.z));
    }

    public CutPlane {
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(normal, "normal");
        if (isNonFinite(point) || isNonFinite(normal)) {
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
        if (isNonFinite(position)) throw new IllegalArgumentException("Position must be finite");
        return position.subtract(point).dot(normal);
    }

    private static boolean isNonFinite(Vec3 vector) {
        return !Double.isFinite(vector.x) || !Double.isFinite(vector.y) || !Double.isFinite(vector.z);
    }
}
