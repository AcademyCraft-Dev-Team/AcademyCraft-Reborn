package org.academy.internal.client.render.erosion;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.util.FastColor.ARGB32;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.state.QuadData;
import org.academy.api.common.geometry.MaterialGrid.Face;
import java.util.List;

final class TerrainQuad {
    private TerrainQuad() {
    }

    static void clip(Face face, List<BakedQuad> templates, List<BakedQuad> out) {
        var axis = face.normal().getAxis();
        var bounds = new AABB(face.a(), face.c());
        int before = out.size();
        for (var template : templates) {
            if (template.getDirection() != face.normal()) continue;
            var origin = new Vec3(QuadData.position(template, 0));
            var opposite = new Vec3(QuadData.position(template, 2));
            double plane = face.a().get(axis);
            if (Math.abs(origin.get(axis) - plane) > 1e-5 || Math.abs(opposite.get(axis) - plane) > 1e-5) continue;
            var right = new Vec3(QuadData.position(template, 1));
            var left = new Vec3(QuadData.position(template, 3));
            if (Math.abs(right.get(axis) - plane) > 1e-5 || Math.abs(left.get(axis) - plane) > 1e-5) continue;
            var a = clamp(origin, bounds);
            var b = clamp(right, bounds);
            var c = clamp(opposite, bounds);
            var d = clamp(left, bounds);
            if (a.distanceToSqr(b) < 1e-12 || a.distanceToSqr(d) < 1e-12) continue;
            if (a.equals(origin) && b.equals(right) && c.equals(opposite) && d.equals(left)) {
                out.add(template);
                continue;
            }
            var u = right.subtract(origin);
            var v = left.subtract(origin);
            var p = Coordinates.of(a, origin, u, v);
            var q = Coordinates.of(b, origin, u, v);
            var r = Coordinates.of(c, origin, u, v);
            var s = Coordinates.of(d, origin, u, v);
            var vertices = template.getVertices().clone();
            var points = List.of(a, b, c, d);
            int index = 0;
            for (var coords : List.of(p, q, r, s)) {
                long uv = coords.uv(template);
                ErodedTerrainModel.writeVertex(vertices, index, points.get(index / QuadData.STRIDE),
                        QuadData.unpackU(uv), QuadData.unpackV(uv));
                vertices[index + 3] = coords.color(template);
                index += QuadData.STRIDE;
            }
            out.add(new BakedQuad(vertices, template.getTintIndex(), face.normal(), template.getSprite(),
                    template.isShade(), template.hasAmbientOcclusion()));
        }
        if (out.size() == before) {
            var template = templates.getFirst();
            out.add(ErodedTerrainModel.projected(face, template.getSprite(), template.getTintIndex(), -1, 0));
        }
    }

    private static Vec3 clamp(Vec3 point, AABB bounds) {
        return new Vec3(Math.clamp(point.x, bounds.minX, bounds.maxX), Math.clamp(point.y, bounds.minY, bounds.maxY),
                Math.clamp(point.z, bounds.minZ, bounds.maxZ));
    }

    static long uv(BakedQuad source, Vec3 point) {
        var origin = new Vec3(QuadData.position(source, 0));
        var u = new Vec3(QuadData.position(source, 1)).subtract(origin);
        var v = new Vec3(QuadData.position(source, 3)).subtract(origin);
        return Coordinates.of(point, origin, u, v).uv(source);
    }

    private record Coordinates(double u, double v) {
        static Coordinates of(Vec3 point, Vec3 origin, Vec3 du, Vec3 dv) {
            var offset = point.subtract(origin);
            return new Coordinates(Math.clamp(offset.dot(du) / Math.max(1e-8, du.lengthSqr()), 0, 1),
                    Math.clamp(offset.dot(dv) / Math.max(1e-8, dv.lengthSqr()), 0, 1));
        }

        private float interpolate(float a, float b, float c, float d) {
            return (float) ((1 - v) * ((1 - u) * a + u * b) + v * ((1 - u) * d + u * c));
        }

        long uv(BakedQuad source) {
            return QuadData.pack(
                    interpolate(QuadData.u(source, 0), QuadData.u(source, 1), QuadData.u(source, 2), QuadData.u(source, 3)),
                    interpolate(QuadData.v(source, 0), QuadData.v(source, 1), QuadData.v(source, 2), QuadData.v(source, 3)));
        }

        int color(BakedQuad source) {
            var data = source.getVertices();
            int stride = QuadData.STRIDE;
            return ARGB32.lerp((float) v, ARGB32.lerp((float) u, data[3], data[stride + 3]),
                    ARGB32.lerp((float) u, data[3 * stride + 3], data[2 * stride + 3]));
        }
    }
}
