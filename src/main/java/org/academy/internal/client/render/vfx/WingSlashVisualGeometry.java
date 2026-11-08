package org.academy.internal.client.render.vfx;

import net.minecraft.world.phys.Vec3;

/** Presentation-only feather roots; the terrain-clipped server tip remains authoritative. */
final class WingSlashVisualGeometry {
    private WingSlashVisualGeometry() {}

    static Vec3 root(Vec3 eye, Vec3 tip, int blade) {
        var delta = tip.subtract(eye);
        double length = delta.length();
        if (length < 1.0E-6) return eye;
        var forward = delta.scale(1 / length);
        var right = new Vec3(-forward.z, 0, forward.x);
        right = right.lengthSqr() < 1.0E-8 ? new Vec3(1, 0, 0) : right.normalize();
        var up = right.cross(forward).normalize();
        double scale = Math.min(1, length / .75);
        // Eye-rooted radial sheets collapse to a line in first person. Start at the shoulder and
        // slightly ahead of the near plane, retaining ordinary world depth and the clipped endpoint.
        return eye.add(right.scale((blade < 2 ? -.65 : .65) * scale))
                .add(up.scale(-.35 * scale)).add(forward.scale(.3 * scale));
    }
}
