package org.academy.api.client.render.cut;

import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/**
 * An immutable vertex after model animation, in a shared model-local coordinate space.
 * Position and normal components are bounded to 1e12 to keep clipping arithmetic finite.
 */
public record CutVertex(Vec3 position, float u, float v, Vec3 normal, int color, int light, int overlay) {
    public CutVertex {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(normal, "normal");
        if (outOfBounds(position) || outOfBounds(normal) || !Float.isFinite(u) || !Float.isFinite(v)) {
            throw new IllegalArgumentException("Cut vertices must contain finite, bounded attributes");
        }
    }

    public CutVertex(Vec3 position, float u, float v, Vec3 normal, int color) {
        this(position, u, v, normal, color, 0, 0);
    }

    /** Interpolates texture, color, normal and both packed light/overlay coordinates. */
    public CutVertex interpolate(CutVertex other, double amount) {
        Objects.requireNonNull(other, "other");
        if (!Double.isFinite(amount) || amount < 0 || amount > 1) {
            throw new IllegalArgumentException("Interpolation amount must be in [0, 1]");
        }
        var interpolatedNormal = normal.lerp(other.normal, amount);
        double length = interpolatedNormal.length();
        if (length > 1.0e-12) interpolatedNormal = interpolatedNormal.scale(1 / length);
        else interpolatedNormal = normal;
        return new CutVertex(position.lerp(other.position, amount),
                (float) (u + ((double) other.u - u) * amount), (float) (v + ((double) other.v - v) * amount),
                interpolatedNormal, interpolatePacked(color, other.color, amount, 8),
                interpolatePacked(light, other.light, amount, 16),
                interpolatePacked(overlay, other.overlay, amount, 16));
    }

    static boolean finite(Vec3 vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }

    private static boolean outOfBounds(Vec3 vector) {
        return !(finite(vector) && Math.abs(vector.x) <= 1.0e12
                && Math.abs(vector.y) <= 1.0e12 && Math.abs(vector.z) <= 1.0e12);
    }

    private static int interpolatePacked(int first, int second, double amount, int bits) {
        int mask = (1 << bits) - 1;
        int result = 0;
        for (int shift = 0; shift < 32; shift += bits) {
            int a = (first >>> shift) & mask;
            int b = (second >>> shift) & mask;
            result |= (int) Math.round(a + (b - a) * amount) << shift;
        }
        return result;
    }
}
