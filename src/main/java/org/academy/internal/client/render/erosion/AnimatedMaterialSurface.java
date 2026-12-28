package org.academy.internal.client.render.erosion;

import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.common.erosion.LivingErosion.Frame;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/** A clipped point stays attached to its source triangle while the original renderer animates it. */
public final class AnimatedMaterialSurface {
    private static final WeakHashMap<Object,Binding> BINDINGS = new WeakHashMap<>();
    private record Point(float b, float c) {
        CutVertex sample(CutTriangle tri) {
            if (b == 0 && c == 0) return tri.a();
            if (b == 1) return tri.b();
            if (c == 1) return tri.c();
            double cb = Math.clamp(c,0,1);
            var ab = tri.a().interpolate(tri.b(), Math.clamp(b / (1-cb),0,1));
            return ab.interpolate(tri.c(), cb);
        }
    }
    private record Face(int triangle, Point a, Point b, Point c, MaterialGrid.Finish finish, Vec3 position) {}
    private record Binding(long topology, MaterialGrid solid, MaterialGrid original, List<Face> faces) {}
    private AnimatedMaterialSurface() {}

    public static CutMesh animate(Object actor, CutMesh posed, Frame frame, MaterialGrid remaining, MaterialGrid original, double now) {
        long topology = 1;
        for (var tri : posed.triangles()) {
            topology = 31*topology + tri.materialId();
            topology = 31*topology + tri.componentId();
            for (var v : tri.vertices()) {
                topology = 31*topology + Float.floatToIntBits(v.u());
                topology = 31*topology + Float.floatToIntBits(v.v());
            }
        }
        var binding = BINDINGS.get(actor);
        if (binding == null || binding.topology != topology || binding.original != original
                || !binding.solid.sameOccupancy(remaining)) {
            var indexed = new ArrayList<CutTriangle>(posed.triangles().size());
            for (var tri : posed.triangles())
                indexed.add(new CutTriangle(0,indexed.size(),mark(tri.a(),0,0),mark(tri.b(),1,0),mark(tri.c(),0,1)));
            var faces = new ArrayList<Face>();
            MaterialSurface.clip(new CutMesh(indexed), frame, remaining, original, (t, finish) ->
                    faces.add(new Face(t.componentId(), point(t.a()), point(t.b()), point(t.c()), finish,
                            MaterialSurface.center(t))));
            binding = new Binding(topology, remaining, original, List.copyOf(faces));
            BINDINGS.put(actor,binding);
        }
        var geometry = new ArrayList<CutTriangle>(binding.faces.size());
        for (var face : binding.faces) {
            var tri = posed.triangles().get(face.triangle);
            float heat = face.finish == MaterialGrid.Finish.ORIGINAL ? 0 : remaining.heat().at(face.position, now);
            geometry.add(new CutTriangle(tri.materialId(),tri.componentId(), ThermalFinish.shade(face.a.sample(tri), face.finish, heat),
                    ThermalFinish.shade(face.b.sample(tri), face.finish, heat), ThermalFinish.shade(face.c.sample(tri), face.finish, heat)));
        }
        return new CutMesh(geometry);
    }

    private static CutVertex mark(CutVertex v,float u,float w) { return new CutVertex(v.position(),u,w,v.normal(),-1); }
    private static Point point(CutVertex v) { return new Point(v.u(),v.v()); }
}
