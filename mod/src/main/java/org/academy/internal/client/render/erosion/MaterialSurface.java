package org.academy.internal.client.render.erosion;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.common.erosion.LivingErosion.Frame;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Function;

public final class MaterialSurface {
    private static final Map<MaterialGrid, Regions> BOXES = new WeakHashMap<>();

    private MaterialSurface() {
    }

    static Vec3 center(CutTriangle tri) {
        return tri.a().position().add(tri.b().position()).add(tri.c().position()).scale(1. / 3);
    }

    static List<FrozenFace> freeze(CutMesh mesh, Frame frame, MaterialGrid mask, MaterialGrid original) {
        var output = new ArrayList<FrozenFace>();
        clip(mesh, frame, mask, original, (tri, finish) -> output.add(new FrozenFace(tri, finish, center(tri))));
        return List.copyOf(output);
    }

    static CutMesh shade(List<FrozenFace> faces, MaterialGrid grid, double now) {
        var output = new ArrayList<CutTriangle>(faces.size());
        for (var face : faces) {
            var tri = face.triangle;
            if (face.finish == MaterialGrid.Finish.ORIGINAL) {
                output.add(tri);
                continue;
            }
            float heat = grid.heat().at(face.position, now);
            output.add(new CutTriangle(tri.materialId(), tri.componentId(), ThermalFinish.shade(tri.a(), face.finish, heat),
                    ThermalFinish.shade(tri.b(), face.finish, heat), ThermalFinish.shade(tri.c(), face.finish, heat)));
        }
        return new CutMesh(output);
    }

    static void clip(CutMesh mesh, Frame frame, MaterialGrid mask, MaterialGrid original,
                     BiConsumer<CutTriangle, MaterialGrid.Finish> output) {
        var regions = BOXES.get(mask);
        if (regions == null || regions.original != original) {
            var skin = original.skinMask(mask);
            var hot = skin.bordering(MaterialGrid.FULL.subtract(skin));
            var rest = skin.subtract(hot);
            var soot = rest.bordering(hot);
            var items = new ArrayList<Region>();
            addRegions(items, rest.subtract(soot), MaterialGrid.Finish.ORIGINAL);
            addRegions(items, soot, MaterialGrid.Finish.CHARRED);
            addRegions(items, hot, MaterialGrid.Finish.MOLTEN);
            regions = new Regions(original, List.copyOf(items));
            BOXES.put(mask, regions);
        }
        for (var tri : mesh.triangles()) {
            var a = local(tri.a(), frame);
            var b = local(tri.b(), frame);
            var c = local(tri.c(), frame);
            var bounds = new AABB(a.position(), b.position()).minmax(new AABB(c.position(), c.position()));
            for (var region : regions.items) {
                var box = region.bounds;
                if (bounds.maxX < box.minX || bounds.minX >= box.maxX || bounds.maxY < box.minY || bounds.minY >= box.maxY
                        || bounds.maxZ < box.minZ || bounds.minZ >= box.maxZ) continue;
                List<CutVertex> polygon = List.of(a, b, c);
                for (var axis : Direction.Axis.values()) {
                    if (bounds.min(axis) < box.min(axis)) polygon = plane(polygon, axis, box.min(axis), true);
                    if (bounds.max(axis) > box.max(axis)) polygon = plane(polygon, axis, box.max(axis), false);
                }
                for (int i = 1; i + 1 < polygon.size(); i++)
                    output.accept(new CutTriangle(tri.materialId(), tri.componentId(), polygon.getFirst(), polygon.get(i), polygon.get(i + 1)), region.finish);
            }
        }
    }

    private static void addRegions(List<Region> regions, MaterialGrid grid, MaterialGrid.Finish finish) {
        for (var b : grid.shape().toAabbs())
            regions.add(new Region(new AABB(low(b.minX), low(b.minY),
                    low(b.minZ), high(b.maxX), high(b.maxY), high(b.maxZ)), finish));
    }

    private static double low(double value) {
        return value == 0 ? Double.NEGATIVE_INFINITY : value;
    }

    private static double high(double value) {
        return value == 1 ? Double.POSITIVE_INFINITY : value;
    }

    private static CutVertex local(CutVertex v, Frame frame) {
        var n = v.normal().yRot(frame.yaw() * Mth.DEG_TO_RAD).multiply(frame.size()).normalize();
        return new CutVertex(frame.unit(v.position()), v.u(), v.v(), n, v.color(), 0, v.overlay());
    }

    private static List<CutVertex> plane(List<CutVertex> polygon, Direction.Axis axis, double value, boolean above) {
        if (polygon.isEmpty()) return polygon;
        var result = new ArrayList<CutVertex>();
        var last = polygon.getLast();
        double previous = last.position().get(axis) - value;
        for (var current : polygon) {
            double distance = current.position().get(axis) - value;
            if (previous * distance < 0) result.add(last.interpolate(current, previous / (previous - distance)));
            if (above ? distance >= 0 : distance <= 0) result.add(current);
            last = current;
            previous = distance;
        }
        return result;
    }

    public static void submit(EntityVisualSnapshot surface, PoseStack pose, SubmitNodeCollector out) {
        submit(surface, pose, out, v -> new VoxelLighting.Sample(v.light(), 1));
    }

    static void submit(EntityVisualSnapshot surface, PoseStack pose, SubmitNodeCollector out,
                       Function<CutVertex, VoxelLighting.Sample> light) {
        var groups = new HashMap<Integer, List<CutTriangle>>();
        for (var tri : surface.mesh().triangles())
            groups.computeIfAbsent(tri.materialId(), ignored -> new ArrayList<>()).add(tri);
        groups.forEach((id, tris) -> {
            var type = surface.materials().get(id);
            out.submitCustomGeometry(pose, type, (transform, buffer) -> {
                boolean quads = type.primitiveTopology() == PrimitiveTopology.QUADS;
                for (var tri : tris)
                    for (int i = 0; i < 3; i++) {
                        var v = i == 0 ? tri.a() : i == 1 ? tri.b() : tri.c();
                        var p = v.position();
                        var n = v.normal();
                        var sample = light.apply(v);
                        for (int j = 0; j < (quads && i == 2 ? 2 : 1); j++) {
                            buffer.addVertex(transform, (float) p.x, (float) p.y, (float) p.z).setColor(sample.color(v.color())).setUv(v.u(), v.v())
                                    .setLight(sample.light()).setOverlay(v.overlay()).setNormal(transform, (float) n.x, (float) n.y, (float) n.z);
                        }
                    }
            });
        });
    }

    private record Region(AABB bounds, MaterialGrid.Finish finish) {
    }

    private record Regions(MaterialGrid original, List<Region> items) {
    }

    record FrozenFace(CutTriangle triangle, MaterialGrid.Finish finish, Vec3 position) {
    }
}
