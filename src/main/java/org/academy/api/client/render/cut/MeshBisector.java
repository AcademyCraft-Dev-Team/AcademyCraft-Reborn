package org.academy.api.client.render.cut;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Plane clipping for a frozen model. All solids on each side belong to one resulting half.
 * Caps are generated separately for closed convex components, including overlapping cubes.
 * Open, non-convex and oversized components are clipped but explicitly reported as uncapped.
 */
public final class MeshBisector {
    public static final int DEFAULT_CAP_MATERIAL = -1;
    private static final int MAX_CONVEX_COMPONENT_TRIANGLES = 256;

    private MeshBisector() {
    }

    public record Options(double epsilon, int maxInputTriangles, int maxOutputTriangles, int capMaterialId) {
        public static final Options DEFAULT = new Options(1.0e-6, 8_192, 49_152, DEFAULT_CAP_MATERIAL);

        public Options {
            if (!Double.isFinite(epsilon) || epsilon <= 0 || maxInputTriangles <= 0 || maxOutputTriangles <= 0) {
                throw new IllegalArgumentException("Cut tolerances and budgets must be positive and finite");
            }
        }
    }

    public record SplitResult(CutMesh positive, CutMesh negative, boolean intersects,
                              int capTriangleCount, Set<Integer> uncappedComponents) {
        public SplitResult {
            Objects.requireNonNull(positive, "positive");
            Objects.requireNonNull(negative, "negative");
            uncappedComponents = Set.copyOf(uncappedComponents);
        }
    }

    public static SplitResult split(CutMesh mesh, Vec3 point, Vec3 normal) {
        return split(mesh, point, normal, Options.DEFAULT);
    }

    /**
     * The normal need not be normalized. Touching a surface or missing all solids is not a cut.
     * Invalid geometry and exhausted budgets throw before a partial result can be published.
     */
    public static SplitResult split(CutMesh mesh, Vec3 point, Vec3 normal, Options options) {
        Objects.requireNonNull(mesh, "mesh");
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(normal, "normal");
        Objects.requireNonNull(options, "options");
        double length = normal.length();
        if (!CutVertex.finite(point) || !CutVertex.finite(normal) || !Double.isFinite(length) || length < 1.0e-12) {
            throw new IllegalArgumentException("Cut plane requires a finite point and a nonzero normal");
        }
        if (mesh.triangles().size() > options.maxInputTriangles) {
            throw new IllegalArgumentException("Cut input triangle budget exceeded");
        }
        var plane = new Plane(point, normal.scale(1 / length), options.epsilon);
        var components = new LinkedHashMap<Integer, List<CutTriangle>>();
        for (var triangle : mesh.triangles()) {
            components.computeIfAbsent(triangle.componentId(), ignored -> new ArrayList<>()).add(triangle);
        }
        var positive = new ArrayList<CutTriangle>();
        var negative = new ArrayList<CutTriangle>();
        var uncapped = new LinkedHashSet<Integer>();
        var budget = new OutputBudget(options.maxOutputTriangles);
        boolean intersects = false;
        int caps = 0;
        for (var entry : components.entrySet()) {
            var triangles = entry.getValue();
            boolean hasPositive = false;
            boolean hasNegative = false;
            for (var triangle : triangles) for (var vertex : triangle.vertices()) {
                double distance = plane.distance(vertex.position());
                hasPositive |= distance > 0;
                hasNegative |= distance < 0;
            }
            if (!hasPositive || !hasNegative) {
                budget.reserve(triangles.size());
                (hasNegative ? negative : positive).addAll(triangles);
                continue;
            }
            var section = new PositionPool(options.epsilon);
            for (var triangle : triangles) {
                var vertices = triangle.vertices().stream().map(plane::snap).toList();
                var distances = vertices.stream().mapToDouble(vertex -> plane.distance(vertex.position())).toArray();
                if (distances[0] == 0 && distances[1] == 0 && distances[2] == 0) {
                    budget.reserve(1);
                    positive.add(triangle);
                    continue;
                }
                appendPolygon(positive, clip(vertices, distances, true), triangle, budget, options.epsilon);
                appendPolygon(negative, clip(vertices, distances, false), triangle, budget, options.epsilon);
                collectSection(vertices, distances, section);
            }
            if (section.positions.size() < 3) continue;
            intersects = true;
            if (section.overflow || !closedConvex(triangles, options.epsilon)) {
                uncapped.add(entry.getKey());
                continue;
            }
            caps += cap(section.positions, plane, triangles.getFirst().a(), entry.getKey(), options.capMaterialId,
                    positive, negative, budget);
        }
        return new SplitResult(new CutMesh(positive), new CutMesh(negative), intersects, caps, uncapped);
    }

    private static List<CutVertex> clip(List<CutVertex> vertices, double[] distances, boolean positive) {
        var result = new ArrayList<CutVertex>(4);
        for (int i = 0; i < 3; i++) {
            int next = (i + 1) % 3;
            double currentDistance = distances[i];
            double nextDistance = distances[next];
            boolean inside = positive ? currentDistance >= 0 : currentDistance <= 0;
            boolean nextInside = positive ? nextDistance >= 0 : nextDistance <= 0;
            if (inside) result.add(vertices.get(i));
            if (inside != nextInside && currentDistance != 0 && nextDistance != 0) {
                result.add(vertices.get(i).interpolate(vertices.get(next), currentDistance / (currentDistance - nextDistance)));
            }
        }
        return result;
    }

    private static void appendPolygon(List<CutTriangle> output, List<CutVertex> polygon,
                                      CutTriangle source, OutputBudget budget, double epsilon) {
        for (int i = 1; i + 1 < polygon.size(); i++) {
            var a = polygon.getFirst();
            var b = polygon.get(i);
            var c = polygon.get(i + 1);
            if (b.position().subtract(a.position()).cross(c.position().subtract(a.position())).length() <= epsilon * epsilon) continue;
            budget.reserve(1);
            output.add(new CutTriangle(source.materialId(), source.componentId(), a, b, c));
        }
    }

    private static void collectSection(List<CutVertex> vertices, double[] distances, PositionPool points) {
        for (int i = 0; i < 3; i++) {
            int next = (i + 1) % 3;
            if (distances[i] == 0) points.index(vertices.get(i).position());
            if (distances[i] < 0 && distances[next] > 0 || distances[i] > 0 && distances[next] < 0) {
                points.index(vertices.get(i).position().lerp(vertices.get(next).position(),
                        distances[i] / (distances[i] - distances[next])));
            }
        }
    }

    private static boolean closedConvex(List<CutTriangle> triangles, double epsilon) {
        if (triangles.size() > MAX_CONVEX_COMPONENT_TRIANGLES) return false;
        var points = new PositionPool(epsilon);
        var edges = new HashMap<Edge, EdgeUse>();
        for (var triangle : triangles) {
            int a = points.index(triangle.a().position());
            int b = points.index(triangle.b().position());
            int c = points.index(triangle.c().position());
            if (a == b || b == c || c == a) return false;
            edge(edges, a, b);
            edge(edges, b, c);
            edge(edges, c, a);
        }
        for (var use : edges.values()) if (use.count != 2 || use.direction != 0) return false;
        Vec3 center = average(points.positions);
        for (var triangle : triangles) {
            var origin = triangle.a().position();
            var face = triangle.b().position().subtract(origin).cross(triangle.c().position().subtract(origin));
            double length = face.length();
            if (!Double.isFinite(length) || length <= epsilon * epsilon) return false;
            face = face.scale(1 / length);
            double centerDistance = face.dot(center.subtract(origin));
            if (Math.abs(centerDistance) <= epsilon) return false;
            double side = Math.signum(centerDistance);
            for (var position : points.positions) {
                if (face.dot(position.subtract(origin)) * side < -epsilon) return false;
            }
        }
        return true;
    }

    private static void edge(Map<Edge, EdgeUse> edges, int first, int second) {
        var use = edges.computeIfAbsent(new Edge(Math.min(first, second), Math.max(first, second)), ignored -> new EdgeUse());
        use.count++;
        use.direction += first < second ? 1 : -1;
    }

    private static int cap(List<Vec3> points, Plane plane, CutVertex sample, int component, int material,
                           List<CutTriangle> positive, List<CutTriangle> negative, OutputBudget budget) {
        Vec3 center = average(points);
        Vec3 reference = Math.abs(plane.normal.y) < .9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        Vec3 u = reference.cross(plane.normal).normalize();
        Vec3 v = plane.normal.cross(u);
        var ordered = new ArrayList<>(points);
        ordered.sort(Comparator.comparingDouble(position -> {
            var delta = position.subtract(center);
            return Math.atan2(delta.dot(v), delta.dot(u));
        }));
        int count = 0;
        for (int i = 0; i < ordered.size(); i++) {
            Vec3 first = ordered.get(i);
            Vec3 second = ordered.get((i + 1) % ordered.size());
            if (first.subtract(center).cross(second.subtract(center)).length() <= plane.epsilon * plane.epsilon) continue;
            budget.reserve(2);
            var outsidePositive = plane.normal.scale(-1);
            positive.add(new CutTriangle(material, component,
                    capVertex(center, plane, u, v, outsidePositive, sample),
                    capVertex(second, plane, u, v, outsidePositive, sample),
                    capVertex(first, plane, u, v, outsidePositive, sample)));
            negative.add(new CutTriangle(material, component,
                    capVertex(center, plane, u, v, plane.normal, sample),
                    capVertex(first, plane, u, v, plane.normal, sample),
                    capVertex(second, plane, u, v, plane.normal, sample)));
            count += 2;
        }
        return count;
    }

    private static CutVertex capVertex(Vec3 position, Plane plane, Vec3 u, Vec3 v, Vec3 normal, CutVertex sample) {
        var delta = position.subtract(plane.point);
        return new CutVertex(position, (float) delta.dot(u), (float) delta.dot(v), normal,
                0xFFFFFFFF, sample.light(), sample.overlay());
    }

    private static Vec3 average(List<Vec3> points) {
        var center = Vec3.ZERO;
        for (var position : points) center = center.add(position.scale(1.0 / points.size()));
        return center;
    }

    private record Plane(Vec3 point, Vec3 normal, double epsilon) {
        double distance(Vec3 position) {
            double result = normal.dot(position.subtract(point));
            if (!Double.isFinite(result)) throw new IllegalArgumentException("Cut coordinates exceed finite arithmetic");
            return Math.abs(result) <= epsilon ? 0 : result;
        }

        CutVertex snap(CutVertex vertex) {
            double raw = normal.dot(vertex.position().subtract(point));
            if (Math.abs(raw) > epsilon || raw == 0) return vertex;
            return new CutVertex(vertex.position().subtract(normal.scale(raw)), vertex.u(), vertex.v(),
                    vertex.normal(), vertex.color(), vertex.light(), vertex.overlay());
        }
    }

    private static final class PositionPool {
        final List<Vec3> positions = new ArrayList<>();
        private final double epsilonSquared;
        boolean overflow;

        PositionPool(double epsilon) {
            epsilonSquared = epsilon * epsilon;
        }

        int index(Vec3 position) {
            for (int i = 0; i < positions.size(); i++) {
                if (positions.get(i).distanceToSqr(position) <= epsilonSquared) return i;
            }
            if (positions.size() >= MAX_CONVEX_COMPONENT_TRIANGLES * 3) {
                overflow = true;
                return -1;
            }
            positions.add(position);
            return positions.size() - 1;
        }
    }

    private record Edge(int first, int second) {
    }

    private static final class EdgeUse {
        int count;
        int direction;
    }

    private static final class OutputBudget {
        private final int limit;
        private int used;

        OutputBudget(int limit) {
            this.limit = limit;
        }

        void reserve(int count) {
            if (count > limit - used) throw new IllegalArgumentException("Cut output triangle budget exceeded");
            used += count;
        }
    }
}
