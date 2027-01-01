package org.academy.internal.client.render.vfx;

import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BeamMeltPatchTest {
    private static final Vec3 RAY = new Vec3(0, 0, 1);

    private static CutTriangle plane(double depth, int component) {
        return new CutTriangle(0, component, vertex(-2, -2, depth), vertex(2, -2, depth), vertex(0, 2, depth));
    }

    private static CutVertex vertex(double x, double y, double z) {
        return new CutVertex(new Vec3(x, y, z), (float) x, (float) y, RAY.reverse(), -1);
    }

    @Test
    void clipsOnlyTheFirstSurfaceAndFollowsThePosedTriangle() {
        var front = plane(.1, 1);
        var behind = plane(.6, 2);
        var snapshot = new EntityVisualSnapshot(new CutMesh(List.of(behind, front)), Map.of(), Vec3.ZERO, 0);
        var patch = BeamMeltPatch.select(snapshot, Vec3.ZERO, RAY);
        assertEquals(1, patch.faces().size());
        var face = patch.faces().getFirst();
        assertEquals(front, face.frozen());
        assertFalse(face.matches(behind));
        var moved = plane(.8, 1);
        assertTrue(face.matches(moved));
        assertTrue(face.polygon().size() >= 3);
        for (var point : face.polygon()) {
            assertTrue(point.at(front).length() < .4);
            assertEquals(.7, point.at(moved).z - point.at(front).z, 1e-8);
            assertEquals(point.at(front).x, point.sample(front).u(), 1e-6);
        }
        assertTrue(BeamMeltPatch.select(snapshot, new Vec3(5, 0, 0), RAY).faces().isEmpty());
    }
}
