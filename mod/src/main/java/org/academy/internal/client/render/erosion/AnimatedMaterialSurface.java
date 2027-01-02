package org.academy.internal.client.render.erosion;

import com.mojang.blaze3d.vertex.PoseStack;
import org.academy.api.client.render.state.SubmitNodeCollector;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.common.erosion.LivingErosion.Frame;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;

public final class AnimatedMaterialSurface {
    private static final WeakHashMap<Object, Binding> BINDINGS = new WeakHashMap<>();

    private AnimatedMaterialSurface() {
    }

    public static CutMesh animate(Object actor, CutMesh posed, Frame frame, MaterialGrid remaining, MaterialGrid original, double now) {
        return animate(actor, posed, frame, remaining, original, now, (triangle, heat) -> {
                },
                (v, point, finish, heat) -> ThermalFinish.shade(v, finish, heat));
    }

    public static void submit(Object actor, EntityVisualSnapshot raw, Frame frame, MaterialGrid remaining,
                              MaterialGrid original, double now, PoseStack pose, SubmitNodeCollector output) {
        var embers = new ArrayList<Ember>();
        var lighting = VoxelLighting.current();
        var mesh = animate(actor, raw.mesh(), frame, remaining, original, now, (triangle, heat) -> {
            if (raw.materials().get(triangle.materialId()).sortOnUpload()) return;
            var color = ThermalFinish.tint(MaterialGrid.Finish.MOLTEN, -1, heat);
            embers.add(new Ember(triangle, Math.round(210 * heat) << 24 | (color & 0xffffff)));
        }, (v, point, finish, heat) -> {
            var sample = lighting.moving(raw.origin().add(v.position()), v.normal(), point.shade)
                    .emitting(ThermalFinish.emission(finish, heat));
            return new CutVertex(v.position(), v.u(), v.v(), v.normal(),
                    sample.color(ThermalFinish.tint(finish, v.color(), heat)), sample.light(), v.overlay());
        });
        MaterialSurface.submit(new EntityVisualSnapshot(mesh, raw.materials(), raw.origin(), raw.velocity(),
                raw.omittedSubmissions()), pose, output);
        if (embers.isEmpty()) return;
        output.order(2).submitCustomGeometry(pose, Render.RenderTypes.POS_COLOR_QUADS_NO_DEPTH_WRITE, (transform, buffer) -> {
            for (var ember : embers) {
                var tri = ember.triangle();
                for (int i = 0; i < 4; i++) {
                    var vertex = i == 0 ? tri.a() : i == 1 ? tri.b() : tri.c();
                    var p = vertex.position().add(vertex.normal().scale(.001));
                    buffer.addVertex(transform, (float) p.x, (float) p.y, (float) p.z).setColor(ember.color());
                }
            }
        });
    }

    private static CutMesh animate(Object actor, CutMesh posed, Frame frame, MaterialGrid remaining,
                                   MaterialGrid original, double now, BiConsumer<CutTriangle, Float> molten, Shader shader) {
        long topology = 1;
        for (var tri : posed.triangles()) {
            topology = 31 * topology + tri.materialId();
            topology = 31 * topology + tri.componentId();
            for (var v : tri.vertices()) {
                topology = 31 * topology + Float.floatToIntBits(v.u());
                topology = 31 * topology + Float.floatToIntBits(v.v());
            }
        }
        var binding = BINDINGS.get(actor);
        if (binding == null || binding.topology != topology || binding.original != original
                || !binding.solid.sameOccupancy(remaining)) {
            var indexed = new ArrayList<CutTriangle>(posed.triangles().size());
            for (var tri : posed.triangles())
                indexed.add(new CutTriangle(0, indexed.size(), mark(tri.a(), 0, 0), mark(tri.b(), 1, 0), mark(tri.c(), 0, 1)));
            var faces = new ArrayList<Face>();
            MaterialSurface.clip(new CutMesh(indexed), frame, remaining, original, (t, finish) ->
                    faces.add(new Face(t.componentId(), point(t.a(), remaining), point(t.b(), remaining), point(t.c(), remaining), finish,
                            MaterialSurface.center(t))));
            binding = new Binding(topology, remaining, original, List.copyOf(faces));
            BINDINGS.put(actor, binding);
        }
        var geometry = new ArrayList<CutTriangle>(binding.faces.size());
        for (var face : binding.faces) {
            var tri = posed.triangles().get(face.triangle);
            float heat = face.finish == MaterialGrid.Finish.ORIGINAL ? 0 : remaining.heat().at(face.position, now);
            var surface = new CutTriangle(tri.materialId(), tri.componentId(), shader.shade(face.a.sample(tri), face.a, face.finish, heat),
                    shader.shade(face.b.sample(tri), face.b, face.finish, heat), shader.shade(face.c.sample(tri), face.c, face.finish, heat));
            geometry.add(surface);
            if (heat > 0 && face.finish == MaterialGrid.Finish.MOLTEN) molten.accept(surface, heat);
        }
        return new CutMesh(geometry);
    }

    private static CutVertex mark(CutVertex v, float u, float w) {
        return new CutVertex(v.position(), u, w, v.normal(), -1);
    }

    private static Point point(CutVertex v, MaterialGrid grid) {
        return new Point(v.u(), v.v(), VoxelLighting.local(grid, v.position(), Direction.getNearest(v.normal())));
    }

    private interface Shader {
        CutVertex shade(CutVertex vertex, Point point, MaterialGrid.Finish finish, float heat);
    }

    private record Point(float b, float c, float shade) {
        CutVertex sample(CutTriangle tri) {
            if (b == 0 && c == 0) return tri.a();
            if (b == 1) return tri.b();
            if (c == 1) return tri.c();
            double cb = Math.clamp(c, 0, 1);
            var ab = tri.a().interpolate(tri.b(), Math.clamp(b / (1 - cb), 0, 1));
            return ab.interpolate(tri.c(), cb);
        }
    }

    private record Face(int triangle, Point a, Point b, Point c, MaterialGrid.Finish finish, Vec3 position) {
    }

    private record Binding(long topology, MaterialGrid solid, MaterialGrid original, List<Face> faces) {
    }

    private record Ember(CutTriangle triangle, int color) {
    }
}
