package org.academy.internal.client.render.entitycut;

import com.mojang.blaze3d.PrimitiveTopology;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.MeshBisector;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CutVertexCaptureTest {
    @Test
    void delayedVertexAttributesAndCubeBoundariesSurviveCapture() {
        var triangles = new ArrayList<CutTriangle>();
        var components = new AtomicInteger();
        var capture = new CutVertexCapture(triangles, 7, PrimitiveTopology.QUADS, components::getAndIncrement);
        for (int cube = 0; cube < 2; cube++) {
            CutVertexCapture.beginComponent(capture);
            for (var xy : new float[][]{{0, 0}, {1, 0}, {1, 1}, {0, 1}}) {
                capture.addVertex(xy[0] + cube, xy[1], 2).setColor(0x804488CC)
                        .setUv(xy[0], xy[1]).setLight(0x00E000A0).setOverlay(0x00030006).setNormal(0, 0, 1);
            }
        }
        capture.finish();
        assertEquals(4, triangles.size());
        assertNotEquals(triangles.get(0).componentId(), triangles.get(2).componentId());
        assertEquals(7, triangles.getFirst().materialId());
        assertEquals(0x804488CC, triangles.getFirst().a().color());
        assertEquals(0x00E000A0, triangles.getFirst().a().light());
        assertEquals(6, triangles.getFirst().a().overlay() & 0xFFFF);
        assertEquals(1, triangles.getFirst().c().u());
        assertEquals(1, triangles.getFirst().c().v());
    }

    @Test
    void partialOrUnsupportedGeometryCannotBecomeAReplacement() {
        var capture = new CutVertexCapture(new ArrayList<>(), 0, PrimitiveTopology.QUADS, () -> 0);
        capture.addVertex(0, 0, 0).setColor(-1);
        assertThrows(IllegalArgumentException.class, capture::finish);
        assertThrows(IllegalArgumentException.class, () -> new CutVertexCapture(
                new ArrayList<>(), 0, PrimitiveTopology.LINES, () -> 0));
    }

    @Test
    void implicitThirdPartyCubesSplitIntoWatertightCappableComponents() {
        var triangles = new ArrayList<CutTriangle>();
        var components = new AtomicInteger();
        var capture = new CutVertexCapture(triangles, 1, PrimitiveTopology.QUADS, components::getAndIncrement);
        // Touching coplanar cubes (share x=1 face) + overlapping cube + separated cube, with zero beginComponent calls.
        emitCube(capture, new Matrix4f(), 0, 0, 0, 1, 1, 1, false);
        emitCube(capture, new Matrix4f(), 1, 0, 0, 2, 1, 1, false);
        emitCube(capture, new Matrix4f(), 0.5f, 0.25f, -0.25f, 1.5f, 1.25f, 0.75f, false);
        emitCube(capture, new Matrix4f(), 4, 0, 0, 5, 1, 1, false);
        capture.finish();

        assertEquals(48, triangles.size());
        var ids = distinctComponentIds(triangles);
        assertEquals(4, ids.size());
        for (int cube = 0; cube < 4; cube++) {
            int expected = triangles.get(cube * 12).componentId();
            for (int i = 0; i < 12; i++) {
                assertEquals(expected, triangles.get(cube * 12 + i).componentId());
            }
        }

        var split = MeshBisector.split(new CutMesh(triangles), new Vec3(0, 0.5, 0), new Vec3(0, 1, 0));
        assertTrue(split.intersects());
        assertTrue(split.uncappedComponents().isEmpty(), "All implicit closed cubes must cap cleanly");
        assertTrue(split.capTriangleCount() >= 16);
    }

    @Test
    void openSheetBeforeClosedCubeDoesNotPreventCubeSealingAndCapping() {
        var triangles = new ArrayList<CutTriangle>();
        var components = new AtomicInteger();
        var capture = new CutVertexCapture(triangles, 2, PrimitiveTopology.QUADS, components::getAndIncrement);
        // Single open quad (e.g. cape or hair card) followed by a closed cube (plus a mirrored negative-scale cube).
        emitQuad(capture, new Matrix4f(),
                new Vector3f(-2, 0, 0), new Vector3f(-1, 0, 0),
                new Vector3f(-1, 1, 0), new Vector3f(-2, 1, 0));
        emitCube(capture, new Matrix4f(), 0, 0, 0, 1, 1, 1, false);
        emitCube(capture, new Matrix4f().scale(-1, 1, 1), 2, 0, 0, 3, 1, 1, false);
        capture.finish();

        assertEquals(26, triangles.size());
        assertEquals(3, distinctComponentIds(triangles).size());
        assertEquals(triangles.get(0).componentId(), triangles.get(1).componentId());
        assertNotEquals(triangles.get(0).componentId(), triangles.get(2).componentId());
        assertNotEquals(triangles.get(2).componentId(), triangles.get(14).componentId());

        var split = MeshBisector.split(new CutMesh(triangles), new Vec3(0, 0.5, 0), new Vec3(0, 1, 0));
        assertTrue(split.intersects());
        // Only the open quad is uncapped; both the normal cube and the negative-scale mirrored cube cap cleanly.
        assertEquals(1, split.uncappedComponents().size());
        assertTrue(split.uncappedComponents().contains(triangles.getFirst().componentId()));
    }

    @Test
    void coincidentOpposingOpenQuadDoesNotStealCubeFace() {
        var triangles = new ArrayList<CutTriangle>();
        var components = new AtomicInteger();
        var capture = new CutVertexCapture(triangles, 3, PrimitiveTopology.QUADS, components::getAndIncrement);
        // Open quad coincident with the cube's +X face (x=1) with opposite winding and rotated diagonal.
        emitQuad(capture, new Matrix4f(),
                new Vector3f(1, 0, 0), new Vector3f(1, 0, 1),
                new Vector3f(1, 1, 1), new Vector3f(1, 1, 0));
        emitCube(capture, new Matrix4f(), 0, 0, 0, 1, 1, 1, false);
        capture.finish();

        assertEquals(14, triangles.size());
        assertEquals(2, distinctComponentIds(triangles).size());
        int openId = triangles.get(0).componentId();
        int cubeId = triangles.get(2).componentId();
        assertNotEquals(openId, cubeId);
        for (int i = 2; i < 14; i++) {
            assertEquals(cubeId, triangles.get(i).componentId());
        }

        var split = MeshBisector.split(new CutMesh(triangles), new Vec3(0, 0.5, 0), new Vec3(0, 1, 0));
        assertTrue(split.intersects());
        assertEquals(1, split.uncappedComponents().size());
        assertTrue(split.uncappedComponents().contains(openId));
        assertTrue(split.capTriangleCount() >= 4);
    }

    @Test
    void mixedImplicitAndExplicitSegmentsWithinSingleBatchBothSplitCorrectly() {
        var triangles = new ArrayList<CutTriangle>();
        var components = new AtomicInteger();
        var capture = new CutVertexCapture(triangles, 4, PrimitiveTopology.QUADS, components::getAndIncrement);
        // Two implicit cubes before an explicit beginComponent boundary, then one explicit cube.
        emitCube(capture, new Matrix4f(), 0, 0, 0, 1, 1, 1, false);
        emitCube(capture, new Matrix4f(), 1, 0, 0, 2, 1, 1, false);
        CutVertexCapture.beginComponent(capture);
        emitCube(capture, new Matrix4f(), 3, 0, 0, 4, 1, 1, false);
        capture.finish();

        assertEquals(36, triangles.size());
        assertEquals(3, distinctComponentIds(triangles).size());
        assertNotEquals(triangles.get(0).componentId(), triangles.get(12).componentId());
        assertNotEquals(triangles.get(12).componentId(), triangles.get(24).componentId());
        assertNotEquals(triangles.get(0).componentId(), triangles.get(24).componentId());
    }

    @Test
    void componentIdsStayDeterministicAcrossAnimationPoses() {
        var rot = new Matrix4f().rotateY(0.35f).rotateX(0.2f);
        var frameA = captureTwoCubes(new Matrix4f(rot), new Matrix4f(rot).translate(1.25f, 0, 0).rotateZ(0.15f));
        // Frame B brings cube B into exact coplanar contact with cube A along the rotated local +X axis.
        var frameB = captureTwoCubes(new Matrix4f(rot), new Matrix4f(rot).translate(1.0f, 0, 0));

        assertEquals(24, frameA.size());
        assertEquals(24, frameB.size());
        assertEquals(2, distinctComponentIds(frameA).size());
        assertEquals(2, distinctComponentIds(frameB).size());
        for (int i = 0; i < 12; i++) {
            assertEquals(frameA.get(0).componentId(), frameA.get(i).componentId());
            assertEquals(frameA.get(12).componentId(), frameA.get(12 + i).componentId());
            assertEquals(frameB.get(0).componentId(), frameB.get(i).componentId());
            assertEquals(frameB.get(12).componentId(), frameB.get(12 + i).componentId());
        }
        for (int i = 0; i < frameA.size(); i++) {
            assertEquals(frameA.get(i).componentId(), frameB.get(i).componentId());
        }
    }

    private static List<CutTriangle> captureTwoCubes(Matrix4f poseA, Matrix4f poseB) {
        var triangles = new ArrayList<CutTriangle>();
        var components = new AtomicInteger();
        var capture = new CutVertexCapture(triangles, 0, PrimitiveTopology.QUADS, components::getAndIncrement);
        emitCube(capture, poseA, 0, 0, 0, 1, 1, 1, false);
        emitCube(capture, poseB, 0, 0, 0, 1, 1, 1, false);
        capture.finish();
        return triangles;
    }

    private static LinkedHashSet<Integer> distinctComponentIds(List<CutTriangle> triangles) {
        var ids = new LinkedHashSet<Integer>();
        for (var tri : triangles) ids.add(tri.componentId());
        return ids;
    }

    private static void emitCube(CutVertexCapture capture, Matrix4f pose,
                                 float x0, float y0, float z0, float x1, float y1, float z1,
                                 boolean flipWinding) {
        var v000 = new Vector3f(x0, y0, z0);
        var v100 = new Vector3f(x1, y0, z0);
        var v110 = new Vector3f(x1, y1, z0);
        var v010 = new Vector3f(x0, y1, z0);
        var v001 = new Vector3f(x0, y0, z1);
        var v101 = new Vector3f(x1, y0, z1);
        var v111 = new Vector3f(x1, y1, z1);
        var v011 = new Vector3f(x0, y1, z1);
        Vector3f[][] faces = {
                {v001, v101, v111, v011}, // +Z
                {v100, v000, v010, v110}, // -Z
                {v101, v100, v110, v111}, // +X
                {v000, v001, v011, v010}, // -X
                {v011, v111, v110, v010}, // +Y
                {v000, v100, v101, v001}  // -Y
        };
        for (var face : faces) {
            if (flipWinding) emitQuad(capture, pose, face[0], face[3], face[2], face[1]);
            else emitQuad(capture, pose, face[0], face[1], face[2], face[3]);
        }
    }

    private static void emitQuad(CutVertexCapture capture, Matrix4f pose,
                                 Vector3f a, Vector3f b, Vector3f c, Vector3f d) {
        for (var p : new Vector3f[]{a, b, c, d}) {
            var transformed = pose.transformPosition(new Vector3f(p));
            capture.addVertex(transformed.x, transformed.y, transformed.z)
                    .setColor(-1).setUv(0, 0).setLight(0).setOverlay(0).setNormal(0, 1, 0);
        }
    }
}
