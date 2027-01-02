package org.academy.internal.client.render.erosion;

import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.geometry.MaterialHeat;
import org.academy.internal.common.erosion.LivingErosion.Frame;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AnimatedMaterialSurfaceTest {
    private static CutMesh triangle(double shift) {
        var n = new Vec3(0, 0, 1);
        return new CutMesh(List.of(new CutTriangle(0, 0,
                new CutVertex(new Vec3(-.5 + shift, 0, 0), 0, 0, n, -1),
                new CutVertex(new Vec3(.5 + shift, 0, 0), 1, 0, n, -1),
                new CutVertex(new Vec3(.5 + shift, 1, 0), 1, 1, n, -1))));
    }

    @Test
    void frozenAndAnimatedRimsLoseColorAndEmissiveLightTogether() {
        var actor = new Object();
        var frame = new Frame(new Vec3(1, 1, 1), 0);
        var half = MaterialGrid.box(0, 0, 0, 8, 16, 16).withHeat(MaterialHeat.COLD.touch(MaterialGrid.FULL, 10));
        var source = triangle(0);
        var frozen = MaterialSurface.freeze(source, frame, half, MaterialGrid.FULL);
        int previous = Integer.MAX_VALUE;
        for (int now : new int[]{10, 1260, 2410}) {
            var live = AnimatedMaterialSurface.animate(actor, source, frame, half, MaterialGrid.FULL, now);
            var piece = MaterialSurface.shade(frozen, half, now);
            assertEquals(live.triangles().stream().map(t -> t.a().color()).toList(),
                    piece.triangles().stream().map(t -> t.a().color()).toList());
            int glow = piece.triangles().stream().mapToInt(t -> t.a().light()).max().orElseThrow();
            assertTrue(glow < previous);
            previous = glow;
        }
        assertEquals(0, previous);
    }

    @Test
    void woundFollowsThePosedTriangleAndKeepsInterpolatedUvs() {
        var actor = new Object();
        var frame = new Frame(new Vec3(1, 1, 1), 0);
        var half = MaterialGrid.box(0, 0, 0, 8, 16, 16);
        var first = AnimatedMaterialSurface.animate(actor, triangle(0), frame, half, MaterialGrid.FULL, 0);
        var refreshed = half.withHeat(MaterialHeat.COLD.touch(MaterialGrid.FULL, 1));
        var posed = AnimatedMaterialSurface.animate(actor, triangle(.25), frame, refreshed, MaterialGrid.FULL, 2401);
        assertFalse(first.isEmpty());
        var colors = first.triangles().stream().map(tri -> tri.a().color()).distinct().toList();
        assertEquals(3, colors.size());
        assertTrue(colors.contains(-1));
        assertEquals(first.triangles().size(), posed.triangles().size());
        for (int i = 0; i < first.triangles().size(); i++)
            for (int j = 0; j < 3; j++) {
                var a = first.triangles().get(i).vertices().get(j);
                var b = posed.triangles().get(i).vertices().get(j);
                assertTrue(a.position().x <= 1e-6);
                assertEquals(.25, b.position().x - a.position().x, 1e-6);
                assertEquals(a.u(), b.u());
                assertEquals(a.color(), b.color());
                assertEquals(a.light(), b.light());
            }
    }
}
