package org.academy.internal.client.render.erosion;

import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.quad.BakedColors;
import net.neoforged.neoforge.client.model.quad.BakedNormals;
import org.academy.api.common.geometry.MaterialGrid.Face;

import java.util.List;

final class TerrainQuad {
    private TerrainQuad() {
    }

    static BakedQuad projected(Face face, BakedQuad.MaterialInfo info, BakedColors colors) {
        return new BakedQuad(face.a().toVector3f(), face.b().toVector3f(), face.c().toVector3f(), face.d().toVector3f(),
                projectedUV(info, face.normal(), face.a()), projectedUV(info, face.normal(), face.b()),
                projectedUV(info, face.normal(), face.c()), projectedUV(info, face.normal(), face.d()), face.normal(),
                info, BakedNormals.UNSPECIFIED, colors);
    }

    private static long projectedUV(BakedQuad.MaterialInfo info, Direction normal, Vec3 point) {
        float u = (float) (normal.getStepX() != 0 ? point.z : point.x);
        float v = (float) (normal.getStepY() != 0 ? point.z : 1 - point.y);
        return UVPair.pack(info.sprite().getU(u), info.sprite().getV(v));
    }

    static void clip(Face face, List<BakedQuad> templates, List<BakedQuad> out) {
        var axis = face.normal().getAxis();
        var bounds = new AABB(face.a(), face.c());
        int before = out.size();
        for (var template : templates) {
            if (template.direction() != face.normal()) continue;
            var origin = new Vec3(template.position0());
            var opposite = new Vec3(template.position2());
            double plane = face.a().get(axis);
            if (Math.abs(origin.get(axis) - plane) > 1e-5 || Math.abs(opposite.get(axis) - plane) > 1e-5) continue;
            var right = new Vec3(template.position1());
            var left = new Vec3(template.position3());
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
            var colors = template.bakedColors();
            if (colors != BakedColors.DEFAULT)
                colors = BakedColors.of(p.color(colors), q.color(colors), r.color(colors), s.color(colors));
            out.add(new BakedQuad(a.toVector3f(), b.toVector3f(), c.toVector3f(), d.toVector3f(),
                    p.uv(template), q.uv(template), r.uv(template), s.uv(template), face.normal(),
                    template.materialInfo(), template.bakedNormals(), colors));
        }
        if (out.size() == before) out.add(projected(face, templates.getFirst().materialInfo(), BakedColors.DEFAULT));
    }

    private static Vec3 clamp(Vec3 point, AABB bounds) {
        return new Vec3(Math.clamp(point.x, bounds.minX, bounds.maxX), Math.clamp(point.y, bounds.minY, bounds.maxY),
                Math.clamp(point.z, bounds.minZ, bounds.maxZ));
    }

    static long uv(BakedQuad source, Vec3 point) {
        var origin = new Vec3(source.position0());
        var u = new Vec3(source.position1()).subtract(origin);
        var v = new Vec3(source.position3()).subtract(origin);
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
            long a = source.packedUV0(), b = source.packedUV1(), c = source.packedUV2(), d = source.packedUV3();
            return UVPair.pack(interpolate(UVPair.unpackU(a), UVPair.unpackU(b), UVPair.unpackU(c), UVPair.unpackU(d)),
                    interpolate(UVPair.unpackV(a), UVPair.unpackV(b), UVPair.unpackV(c), UVPair.unpackV(d)));
        }

        int color(BakedColors colors) {
            return ARGB.srgbLerp((float) v, ARGB.srgbLerp((float) u, colors.color(0), colors.color(1)),
                    ARGB.srgbLerp((float) u, colors.color(3), colors.color(2)));
        }
    }
}
