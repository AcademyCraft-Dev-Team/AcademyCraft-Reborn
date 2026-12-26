package org.academy.api.client.render.vfx.lightning;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.AbstractList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LightningMeshBuilderTest {
    @Test
    void emptyViewsHaveNoDataBeforeBuildingAndAfterClear() {
        var mesh = new LightningMeshBuilder();
        assertEmpty(mesh);
        mesh.update(branch(point(0), point(1)), 4, 1);
        mesh.clear();
        assertEmpty(mesh);
        mesh.update(branch(new LightningPoint(), new LightningPoint()), 0, 1);
        assertEmpty(mesh);
    }

    @Test
    void incompletePointsCannotPartiallyOverwriteOrReplaceThePreviousMesh() {
        for (var resolution : new int[]{4, 6}) {
            for (int missing = 0; missing < 3; missing++) {
                var mesh = new LightningMeshBuilder();
                mesh.update(branch(point(0), point(1)), 4, 1);
                var positions = mesh.positions().clone();
                var uvs = mesh.uvs().clone();
                var indices = mesh.indices().clone();
                var end = point(3);
                switch (missing) {
                    case 0 -> end.position = null;
                    case 1 -> end.rightAxis = null;
                    case 2 -> end.upAxis = null;
                }
                var input = branch(point(2), end);
                assertThrows(NullPointerException.class, () -> mesh.update(input, resolution, 1));
                assertEquals(8, mesh.vertexCount());
                assertEquals(24, mesh.indexCount());
                assertArrayEquals(positions, mesh.positions());
                assertArrayEquals(uvs, mesh.uvs());
                assertArrayEquals(indices, mesh.indices());
                mesh.update(branch(point(2), point(3)), resolution, 1, new float[]{2, 1});
                assertEquals(2 * resolution, mesh.vertexCount());
                assertEquals(6 * resolution, mesh.indexCount());
                assertEquals(2f, mesh.positions()[0]);
                assertEquals(2f, mesh.positions()[2]);
            }
        }
    }

    @Test
    void meshUsesThePointItValidatedEvenForALiveView() {
        var mesh = new LightningMeshBuilder();
        for (var resolution : new int[]{4, 4, 6}) {
            var reads = new int[2];
            var points = new AbstractList<LightningPoint>() {
                @Override
                public LightningPoint get(int index) {
                    return ++reads[index] == 1 ? point(index) : new LightningPoint();
                }

                @Override
                public int size() {
                    return reads.length;
                }
            };
            mesh.update(List.of(new LightningBranch(0, 0, 1, 1, points)), resolution, 1);
            assertArrayEquals(new int[]{1, 1}, reads);
            assertEquals(1f, mesh.positions()[resolution * 3 + 2]);
        }
    }

    @Test
    void failedRadiusReadKeepsThePublishedMeshAndItsNextUpdateUsable() {
        var mesh = new LightningMeshBuilder();
        mesh.update(branch(point(0), point(1)), 4, 1);
        var positions = mesh.positions();
        var initial = positions.clone();
        for (var resolution : new int[]{4, 6}) {
            var input = branch(point(2), point(3));
            assertThrows(ArrayIndexOutOfBoundsException.class, () -> mesh.update(input, resolution, 1, new float[]{2}));
            assertSame(positions, mesh.positions());
            assertArrayEquals(initial, positions);
            mesh.update(branch(point(0), point(1)), 4, 1);
            assertSame(positions, mesh.positions());
            assertArrayEquals(initial, positions);
        }
    }

    private static void assertEmpty(TubeMeshView mesh) {
        assertTrue(mesh.isEmpty());
        assertEquals(0, mesh.vertexCount());
        assertEquals(0, mesh.indexCount());
        assertArrayEquals(new float[0], mesh.positions());
        assertArrayEquals(new float[0], mesh.uvs());
        assertArrayEquals(new int[0], mesh.indices());
        var buffer = ByteBuffer.allocate(4);
        mesh.packIndices(buffer);
        assertEquals(0, buffer.remaining());
    }

    private static List<LightningBranch> branch(LightningPoint start, LightningPoint end) {
        return List.of(new LightningBranch(0, 0, 1, 1, List.of(start, end)));
    }

    private static LightningPoint point(float z) {
        var point = new LightningPoint();
        point.position = new Vector3f(0, 0, z);
        point.rightAxis = new Vector3f(1, 0, 0);
        point.upAxis = new Vector3f(0, 1, 0);
        return point;
    }
}
