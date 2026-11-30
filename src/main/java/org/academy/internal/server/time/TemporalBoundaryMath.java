package org.academy.internal.server.time;

import net.minecraft.world.phys.Vec3;

final class TemporalBoundaryMath {
    private TemporalBoundaryMath() {}

    /** Return the first in-field point along a segment, or 1 for an unobstructed move. */
    static double entry(Vec3 start, Vec3 delta, Vec3 center, double radius) {
        double x = start.x - center.x;
        double y = start.y - center.y;
        double z = start.z - center.z;
        double c = x * x + y * y + z * z - radius * radius;
        if (c <= 0.0D) return 0.0D;
        double a = delta.lengthSqr();
        if (a == 0.0D) return 1.0D;
        double b = x * delta.x + y * delta.y + z * delta.z;
        if (b >= 0.0D) return 1.0D;
        double discriminant = b * b - a * c;
        if (discriminant <= 0.0D) return 1.0D;
        double root = Math.sqrt(discriminant);
        double first = c / (-b + root);
        if (first >= 1.0D) return 1.0D;
        double last = (-b + root) / a;
        // Keep the authoritative position slightly inside the field across floating-point rounding.
        return Math.min(first + 1.0E-7D / Math.sqrt(a), first + (last - first) * 0.5D);
    }
}
