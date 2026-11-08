package org.academy.api.client.render.cut;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeshBisectorTest {
    @Test
    void bisectsTexturedCubeIntoTwoClosedHalvesWithOppositeCaps() {
        var result = MeshBisector.split(cube(7, 3, Vec3.ZERO), Vec3.ZERO, new Vec3(1, 0, 0));

        assertTrue(result.intersects());
        assertTrue(result.uncappedComponents().isEmpty());
        assertTrue(result.capTriangleCount() > 0);
        assertEquals(4, volume(result.positive()), 1.0e-9);
        assertEquals(4, volume(result.negative()), 1.0e-9);
        assertClosed(result.positive());
        assertClosed(result.negative());
        for (var triangle : result.positive().triangles()) {
            assertEquals(3, triangle.componentId());
            for (var vertex : triangle.vertices()) assertTrue(vertex.position().x >= -1.0e-9);
            if (triangle.materialId() == MeshBisector.DEFAULT_CAP_MATERIAL) {
                assertEquals(-1, triangle.a().normal().x, 1.0e-9);
            } else {
                assertEquals(7, triangle.materialId());
                for (var vertex : triangle.vertices()) {
                    if (Math.abs(vertex.position().x) < 1.0e-9) assertEquals(.5f, vertex.u(), 1.0e-6f);
                }
            }
        }
        for (var triangle : result.negative().triangles()) {
            for (var vertex : triangle.vertices()) assertTrue(vertex.position().x <= 1.0e-9);
            if (triangle.materialId() == MeshBisector.DEFAULT_CAP_MATERIAL) {
                assertEquals(1, triangle.a().normal().x, 1.0e-9);
            }
        }
    }

    @Test
    void obliqueCutThroughExistingVerticesPreservesVolumeAndWatertightEdges() {
        var result = MeshBisector.split(cube(0, 0, Vec3.ZERO), Vec3.ZERO, new Vec3(1, 1, 0));

        assertTrue(result.intersects());
        assertTrue(result.uncappedComponents().isEmpty());
        assertEquals(8, volume(result.positive()) + volume(result.negative()), 1.0e-9);
        assertEquals(4, volume(result.positive()), 1.0e-9);
        assertClosed(result.positive());
        assertClosed(result.negative());
    }

    @Test
    void offsetObliquePlaneConservesVolumeWithoutEqualHalves() {
        var normal = new Vec3(1, 2, 3);
        var point = new Vec3(.2, .1, -.3);
        var result = MeshBisector.split(cube(0, 0, Vec3.ZERO), point, normal);

        assertTrue(result.intersects());
        assertTrue(result.uncappedComponents().isEmpty());
        assertEquals(8, volume(result.positive()) + volume(result.negative()), 1.0e-8);
        assertTrue(volume(result.positive()) > 0);
        assertTrue(volume(result.negative()) > 0);
        assertClosed(result.positive());
        assertClosed(result.negative());
        for (var triangle : result.positive().triangles()) for (var vertex : triangle.vertices()) {
            assertTrue(vertex.position().subtract(point).dot(normal) >= -1.0e-8);
        }
    }

    @Test
    void overlappingIndependentCubesReceiveIndependentCapsAndOnlyTwoOutputMeshes() {
        var triangles = new ArrayList<>(cube(2, 10, Vec3.ZERO).triangles());
        triangles.addAll(cube(4, 20, new Vec3(0, .5, .5)).triangles());
        var result = MeshBisector.split(new CutMesh(triangles), Vec3.ZERO, new Vec3(1, 0, 0));

        assertTrue(result.uncappedComponents().isEmpty());
        assertEquals(8, volume(result.positive()), 1.0e-9);
        assertEquals(8, volume(result.negative()), 1.0e-9);
        for (int component : new int[]{10, 20}) {
            var half = new CutMesh(result.positive().triangles().stream()
                    .filter(triangle -> triangle.componentId() == component).toList());
            assertEquals(4, volume(half), 1.0e-9);
            assertClosed(half);
            assertTrue(half.triangles().stream().anyMatch(triangle -> triangle.materialId() == -1));
        }
    }

    @Test
    void openSurfaceIsClippedButNeverInventsASolidCap() {
        var cube = cube(0, 0, Vec3.ZERO);
        var result = MeshBisector.split(new CutMesh(cube.triangles().subList(0, 2)), Vec3.ZERO, new Vec3(1, 0, 0));

        assertTrue(result.intersects());
        assertEquals(0, result.capTriangleCount());
        assertEquals(java.util.Set.of(0), result.uncappedComponents());
        assertFalse(result.positive().isEmpty());
        assertFalse(result.negative().isEmpty());
    }

    @Test
    void aMissAndATangentDoNotDuplicateCoplanarSurfacesOrReportACut() {
        var source = cube(0, 0, Vec3.ZERO);
        for (double x : new double[]{1, 2}) {
            var result = MeshBisector.split(source, new Vec3(x, 0, 0), new Vec3(1, 0, 0));
            assertFalse(result.intersects());
            assertTrue(result.positive().isEmpty());
            assertEquals(source, result.negative());
            assertEquals(0, result.capTriangleCount());
        }
        var empty = MeshBisector.split(CutMesh.EMPTY, Vec3.ZERO, new Vec3(0, 1, 0));
        assertFalse(empty.intersects());
        assertTrue(empty.positive().isEmpty());
        assertTrue(empty.negative().isEmpty());
    }

    @Test
    void interpolationRetainsTextureColorLightAndOverlayChannels() {
        var first = new CutVertex(new Vec3(-1, 0, 0), 0, .2f, new Vec3(0, 0, 1),
                0xFF002040, 0x00A00020, 0x00080000);
        var second = new CutVertex(new Vec3(1, 0, 0), 1, .8f, new Vec3(0, 1, 0),
                0xFF4080C0, 0x00E00060, 0x000C0004);
        var middle = first.interpolate(second, .5);

        assertEquals(Vec3.ZERO, middle.position());
        assertEquals(.5, middle.u(), 1.0e-6);
        assertEquals(.5, middle.v(), 1.0e-6);
        assertEquals(0xFF205080, middle.color());
        assertEquals(0x00C00040, middle.light());
        assertEquals(0x000A0002, middle.overlay());
        assertEquals(1, middle.normal().length(), 1.0e-9);
        assertEquals(middle.normal().y, middle.normal().z, 1.0e-9);
    }

    @Test
    void invalidInputsAndBudgetsFailBeforeReturningPartialGeometry() {
        var source = cube(0, 0, Vec3.ZERO);
        assertThrows(IllegalArgumentException.class, () -> MeshBisector.split(source, Vec3.ZERO, Vec3.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> MeshBisector.split(source, new Vec3(Double.NaN, 0, 0), new Vec3(1, 0, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> new CutVertex(new Vec3(Double.POSITIVE_INFINITY, 0, 0), 0, 0, new Vec3(1, 0, 0), -1));
        assertThrows(IllegalArgumentException.class,
                () -> MeshBisector.split(source, Vec3.ZERO, new Vec3(1, 0, 0), new MeshBisector.Options(1.0e-6, 11, 100, -1)));
        assertThrows(IllegalArgumentException.class,
                () -> MeshBisector.split(source, Vec3.ZERO, new Vec3(1, 0, 0), new MeshBisector.Options(1.0e-6, 12, 12, -1)));
        assertThrows(UnsupportedOperationException.class, () -> source.triangles().clear());
    }

    private static CutMesh cube(int material, int component, Vec3 offset) {
        var points = new Vec3[]{new Vec3(-1, -1, -1), new Vec3(1, -1, -1), new Vec3(1, 1, -1), new Vec3(-1, 1, -1),
                new Vec3(-1, -1, 1), new Vec3(1, -1, 1), new Vec3(1, 1, 1), new Vec3(-1, 1, 1)};
        int[][] faces = {{0, 3, 2, 1}, {4, 5, 6, 7}, {0, 4, 7, 3}, {1, 2, 6, 5}, {0, 1, 5, 4}, {3, 7, 6, 2}};
        var triangles = new ArrayList<CutTriangle>();
        for (var face : faces) {
            var normal = points[face[1]].subtract(points[face[0]]).cross(points[face[2]].subtract(points[face[0]])).normalize();
            var vertices = new CutVertex[4];
            for (int i = 0; i < 4; i++) {
                var point = points[face[i]];
                vertices[i] = new CutVertex(point.add(offset), (float) (point.x + 1) / 2,
                        (float) (point.y + 1) / 2, normal, 0xFFFFFFFF, 0x00F000F0, 0);
            }
            triangles.add(new CutTriangle(material, component, vertices[0], vertices[1], vertices[2]));
            triangles.add(new CutTriangle(material, component, vertices[0], vertices[2], vertices[3]));
        }
        return new CutMesh(triangles);
    }

    private static double volume(CutMesh mesh) {
        double result = 0;
        for (var triangle : mesh.triangles()) {
            result += triangle.a().position().dot(triangle.b().position().cross(triangle.c().position())) / 6;
        }
        return result;
    }

    private static void assertClosed(CutMesh mesh) {
        var edges = new HashMap<String, Integer>();
        for (var triangle : mesh.triangles()) {
            var vertices = triangle.vertices();
            for (int i = 0; i < 3; i++) {
                String a = key(vertices.get(i).position());
                String b = key(vertices.get((i + 1) % 3).position());
                String edge = a.compareTo(b) < 0 ? a + "/" + b : b + "/" + a;
                edges.merge(edge, 1, Integer::sum);
            }
        }
        edges.forEach((edge, count) -> assertEquals(2, count, "Open/nonmanifold edge: " + edge));
    }

    private static String key(Vec3 position) {
        return Math.round(position.x * 1.0e8) + "," + Math.round(position.y * 1.0e8) + "," + Math.round(position.z * 1.0e8);
    }
}
