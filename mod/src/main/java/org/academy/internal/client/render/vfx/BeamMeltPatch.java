package org.academy.internal.client.render.vfx;

import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;

import java.util.ArrayList;
import java.util.List;

record BeamMeltPatch(List<Face> faces) {
    static BeamMeltPatch select(EntityVisualSnapshot snap, Vec3 entry, Vec3 direction) {
        var tris = snap.mesh().triangles();
        Vec3 anchor = null, normal = null;
        int component = -1;
        double best = Double.POSITIVE_INFINITY;
        var origin = entry.subtract(direction.scale(.45));
        for (var tri : tris) {
            var a = tri.a().position();
            var ab = tri.b().position().subtract(a);
            var ac = tri.c().position().subtract(a);
            var n = ab.cross(ac);
            double den = n.dot(direction);
            if (Math.abs(den) < 1e-9) continue;
            double t = n.dot(a.subtract(origin)) / den;
            if (t < 0 || t > 2 || t >= best) continue;
            var q = origin.add(direction.scale(t)).subtract(a);
            double u = q.cross(ac).dot(n) / n.lengthSqr(), v = ab.cross(q).dot(n) / n.lengthSqr();
            if (u < 0 || v < 0 || u + v > 1) continue;
            best = t;
            anchor = a.add(q);
            normal = n.normalize();
            component = tri.componentId();
        }
        if (anchor == null) return new BeamMeltPatch(List.of());
        var axis = (Math.abs(normal.y) < .8 ? new Vec3(0, 1, 0) : new Vec3(0, 0, 1)).cross(normal).normalize();
        var up = normal.cross(axis);
        var along = axis.add(up.scale(.3)).normalize();
        var across = normal.cross(along);
        var faces = new ArrayList<Face>();
        for (int index = 0; index < tris.size() && faces.size() < 20; index++) {
            var tri = tris.get(index);
            if (tri.componentId() != component) continue;
            var a = tri.a().position();
            var faceNormal = tri.b().position().subtract(a).cross(tri.c().position().subtract(a)).normalize();
            if (faceNormal.dot(normal) < .7 || Math.abs(a.subtract(anchor).dot(normal)) > .06) continue;
            List<Point> polygon = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                var p = tri.vertices().get(i).position().subtract(anchor);
                polygon.add(new Point(i == 1 ? 1 : 0, i == 2 ? 1 : 0, .5 + p.dot(along) / .48, .24 + p.dot(across) / .22));
            }
            for (int edge = 0; edge < 4; edge++) polygon = clip(polygon, edge);
            if (polygon.size() >= 3) faces.add(new Face(index, tri, List.copyOf(polygon)));
        }
        return new BeamMeltPatch(List.copyOf(faces));
    }

    private static List<Point> clip(List<Point> input, int edge) {
        if (input.isEmpty()) return input;
        var result = new ArrayList<Point>();
        var previous = input.getLast();
        double before = margin(previous, edge);
        for (var point : input) {
            double after = margin(point, edge);
            if ((before < 0) != (after < 0)) result.add(previous.lerp(point, before / (before - after)));
            if (after >= 0) result.add(point);
            previous = point;
            before = after;
        }
        return result;
    }

    private static double margin(Point p, int edge) {
        return switch (edge) {
            case 0 -> p.u;
            case 1 -> 1 - p.u;
            case 2 -> p.v;
            default -> 1 - p.v;
        };
    }

    record Point(double b, double c, double u, double v) {
        Vec3 at(CutTriangle tri) {
            return tri.a().position().scale(1 - b - c).add(tri.b().position().scale(b)).add(tri.c().position().scale(c));
        }

        CutVertex sample(CutTriangle tri) {
            double sum = Math.clamp(b + c, 0, 1);
            if (sum < 1e-9) return tri.a();
            return tri.a().interpolate(tri.b().interpolate(tri.c(), Math.clamp(c / sum, 0, 1)), sum);
        }

        Point lerp(Point to, double t) {
            return new Point(b + (to.b - b) * t, c + (to.c - c) * t, u + (to.u - u) * t, v + (to.v - v) * t);
        }
    }

    record Face(int index, CutTriangle frozen, List<Point> polygon) {
        private static boolean sameUv(CutVertex a, CutVertex b) {
            return a.u() == b.u() && a.v() == b.v();
        }

        boolean matches(CutTriangle tri) {
            return frozen.componentId() == tri.componentId() && frozen.materialId() == tri.materialId()
                    && sameUv(frozen.a(), tri.a()) && sameUv(frozen.b(), tri.b()) && sameUv(frozen.c(), tri.c());
        }
    }
}
