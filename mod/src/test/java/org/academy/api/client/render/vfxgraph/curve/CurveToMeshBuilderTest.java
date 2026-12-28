package org.academy.api.client.render.vfxgraph.curve;
import org.academy.api.client.render.vfxgraph.curve.CurveBuffer;
import org.academy.internal.client.render.vfxgraph.arc.ArcCurve;
import org.academy.internal.client.render.vfxgraph.arc.ArcTestSupport;
import org.academy.internal.client.render.vfxgraph.arc.CurveGenerator;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CurveToMeshBuilderTest {

    @Test
    void streamingAppendHonorsOffsetsAndNeverJoinsAcrossMovingHoles() {
        var arc = new ArcCurve();
        arc.addPoint(0, 0, 0, .1f, 0, 0);
        arc.addPoint(0, 1, 0, .1f, 0, 0);
        arc.addPoint(5, 1, 0, .1f, 0, 1); // isolated hole sample
        arc.addPoint(10, 1, 0, .1f, 0, 0);
        arc.addPoint(10, 2, 0, .1f, 0, 0);
        var vertices = ByteBuffer.allocate(16 * 48);
        var indices = ByteBuffer.allocate(48 * 4);
        assertEquals(16, CurveToMeshBuilder.append(arc, 4, 1, 1, 1, 1, 1, vertices, indices, 100));
        assertEquals(vertices.capacity(), vertices.position());
        assertEquals(indices.capacity(), indices.position());
        indices.flip();
        for (var i = 0; i < 48; i++) {
            var index = indices.getInt();
            assertTrue(i < 24 ? index >= 100 && index < 108 : index >= 108 && index < 116);
        }
        vertices.clear();
        indices.clear();
        arc = new ArcCurve();
        assertEquals(0, CurveToMeshBuilder.append(arc, 4, 1, 1, 1, 1, 1, vertices, indices, 0));
        assertEquals(0, vertices.position());
        assertEquals(0, indices.position());
    }

    @Test
    void buildSimpleArc() {
        var arc = new ArcCurve();
        CurveGenerator.generate(arc, 0, 0, 0, 0, 1, 0, 0.01f, 12,
                0.8f, 0.2f, 0.4f, 1f, 1.0f, 42L,
                0, 0, 0, 0.3f, 0.35f, 0.6f, 2.0f);

        var mesh = CurveToMeshBuilder.build(arc, 8, 0.8f, 0.2f, 0.4f, 1f, 0.6f);

        // 12 control points × 8 verts/ring = 96 vertices
        assertEquals(12 * 8, mesh.vertexCount());
        // (12-1) × 8 × 6 = 528 indices
        assertEquals(11 * 8 * 6, mesh.indexCount());
        assertEquals(mesh.vertexCount() * CurveToMeshBuilder.FLOATS_PER_VERTEX * 4, mesh.vertexBytes());
    }

    @Test
    void thinCurveResolutionCapRespectsOutputAndResetsOnPoolReuse() {
        var buffer = new CurveBuffer();
        var arc = ArcTestSupport.add(buffer);
        arc.addPoint(0, 0, 0, 0.05f, 0);
        arc.addPoint(0, 1, 0, 0.05f, 0);
        arc.setMaxTubeSegments(6);
        assertEquals(12, CurveToMeshBuilder.build(arc, 12, 1, 1, 1, 1, 1).vertexCount());
        assertEquals(8, CurveToMeshBuilder.build(arc, 4, 1, 1, 1, 1, 1).vertexCount());
        arc.setEndCap(true);
        buffer.clear();
        var reused = ArcTestSupport.add(buffer);
        assertEquals(0, reused.maxTubeSegments(), "A later main column must not inherit attachment LOD");
        assertFalse(reused.endCap(), "Ordinary arcs must not inherit the beam's terminal disk");
    }

    @Test
    void flatEndCapsPreserveRunBoundariesOffsetsAndOutwardNormals() {
        var arc = new ArcCurve();
        arc.setEndCap(true);
        arc.addPoint(0, 0, 0, 2, 0, 0);
        arc.addPoint(0, 0, 5, 2, 0, 0);
        arc.addPoint(10, 0, 0, 1, 0, 1);
        arc.addPoint(10, 0, 3, 1, 0, 1);
        var size = CurveToMeshBuilder.measure(arc, 8);
        assertEquals(50, size.vertices());
        assertEquals(144, size.indices());
        var vertices = ByteBuffer.allocate(size.vertices() * 48);
        var indices = ByteBuffer.allocate(size.indices() * 4);
        assertEquals(size.vertices(), CurveToMeshBuilder.append(arc, 8, 1, 1, 1, 1, 1,
                vertices, indices, 100));
        assertEquals(vertices.capacity(), vertices.position());
        assertEquals(indices.capacity(), indices.position());
        indices.flip();
        for (var i = 0; i < size.indices(); i++) {
            var index = indices.getInt();
            assertTrue(i < 72 ? index >= 100 && index < 125 : index >= 125 && index < 150);
        }
        for (var run = 0; run < 2; run++) {
            var cap = run * 25 + 16;
            for (var i = cap; i < cap + 9; i++) {
                assertEquals(run == 0 ? 5 : 3, vertices.getFloat(i * 48 + 8), 0.0001f);
                assertEquals(0, vertices.getFloat(i * 48 + 12), 0.0001f);
                assertEquals(0, vertices.getFloat(i * 48 + 16), 0.0001f);
                assertEquals(1, vertices.getFloat(i * 48 + 20), 0.0001f);
            }
            int a = cap * 48, b = (cap + 1) * 48, center = (cap + 8) * 48;
            var ax = vertices.getFloat(a) - vertices.getFloat(center);
            var ay = vertices.getFloat(a + 4) - vertices.getFloat(center + 4);
            var bx = vertices.getFloat(b) - vertices.getFloat(center);
            var by = vertices.getFloat(b + 4) - vertices.getFloat(center + 4);
            assertTrue(ax * by - ay * bx > 0, "Cap winding must face the forward tangent");
        }
    }

    @Test
    void buildEmptyArcReturnsEmpty() {
        var arc = new ArcCurve();
        var mesh = CurveToMeshBuilder.build(arc, 8, 1, 1, 1, 1, 0.6f);
        assertEquals(0, mesh.vertexCount());
        assertEquals(0, mesh.indexCount());
    }

    @Test
    void buildSinglePointArcReturnsEmpty() {
        var arc = new ArcCurve();
        arc.addPoint(0, 0, 0, 0.01f, 0);
        var mesh = CurveToMeshBuilder.build(arc, 8, 1, 1, 1, 1, 0.6f);
        assertEquals(0, mesh.vertexCount());
    }

    @Test
    void vertexBufferContainsValidData() {
        var arc = new ArcCurve();
        arc.addPoint(0, 0, 0, 0.01f, 0);
        arc.addPoint(0, 1, 0, 0.01f, 0);
        arc.setColor(1, 0.5f, 0.2f, 1f);

        var mesh = CurveToMeshBuilder.build(arc, 4, 1, 0.5f, 0.2f, 1f, 0.6f);

        // 2 points × 4 verts/ring = 8 vertices
        assertEquals(8, mesh.vertexCount());

        // Read first vertex: position should be near origin
        var buf = mesh.vertexBuffer();
        var px = buf.getFloat(0);
        var py = buf.getFloat(4);
        var pz = buf.getFloat(8);
        // Normal should be near unit length
        var nx = buf.getFloat(12);
        var ny = buf.getFloat(16);
        var nz = buf.getFloat(20);
        var nlen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        assertEquals(1.0f, nlen, 0.01f,
                () -> "Normal should be unit length at vertex (" + px + ", " + py + ", " + pz + ")");
    }

    @Test
    void buildWithBranching() {
        var arc = new ArcCurve();
        CurveGenerator.generate(arc, 0, 0, 0, 0, 1, 0, 0.01f, 12,
                0.8f, 0.2f, 0.4f, 1f, 1.0f, 42L,
                1, 2, 1.57f, 0.3f, 0.35f, 0.6f, 2.0f);

        // With branching, arc should have >12 points
        assertTrue(arc.size() > 12);

        var mesh = CurveToMeshBuilder.build(arc, 8, 0.8f, 0.2f, 0.4f, 1f, 0.6f);
        assertTrue(mesh.vertexCount() > 12 * 8, "Branching should produce more vertices");
        assertTrue(mesh.indexCount() > 0);
    }

    @Test
    void indexValuesAreValid() {
        var arc = new ArcCurve();
        arc.addPoint(0, 0, 0, 0.01f, 0);
        arc.addPoint(0, 1, 0, 0.01f, 0);

        var mesh = CurveToMeshBuilder.build(arc, 4, 1, 1, 1, 1, 0.6f);

        for (var i = 0; i < mesh.indexCount(); i++) {
            assertTrue(mesh.indices()[i] >= 0 && mesh.indices()[i] < mesh.vertexCount(),
                    "Index out of range: " + mesh.indices()[i]);
        }
    }

    /**
     * 互不相连的分段（不同 segment）必须各自成 run，不得被缝成一根管（顶点连接问题回归）。
     */
    @Test
    void disconnectedSegmentsAreBuiltAsSeparateRuns() {
        var arc = new ArcCurve();
        // run 0：y=0..1；run 1：起点 (10,0,0)（与 run 0 相距 10，若被缝合会出现跨越空间的管）
        arc.addPoint(0, 0, 0, 0.01f, 0, 0);
        arc.addPoint(0, 1, 0, 0.01f, 0, 0);
        arc.addPoint(10, 0, 0, 0.01f, 0, 1);
        arc.addPoint(10, 1, 0, 0.01f, 0, 1);

        var mesh = CurveToMeshBuilder.build(arc, 4, 1, 1, 1, 1, 0.6f);

        // 2 runs × 2 点 × 4 环 = 16 顶点；2 runs × 1 对 × 4 × 6 = 48 索引（而非 3 对 = 72）
        assertEquals(16, mesh.vertexCount());
        assertEquals(48, mesh.indexCount());

        // 前 24 个索引只引用 run0 顶点 [0,8)，后 24 个只引用 run1 顶点 [8,16)
        for (var i = 0; i < 24; i++) {
            assertTrue(mesh.indices()[i] >= 0 && mesh.indices()[i] < 8,
                    "run0 索引越界: " + mesh.indices()[i]);
        }
        for (var i = 24; i < 48; i++) {
            assertTrue(mesh.indices()[i] >= 8 && mesh.indices()[i] < 16,
                    "run1 索引越界: " + mesh.indices()[i]);
        }
    }

    /**
     * CurveGenerator 的每根分支应获得独立 segment id → 建管时分成独立 run。
     */
    @Test
    void generatorAssignsDistinctSegmentPerBranch() {
        var arc = new ArcCurve();
        CurveGenerator.generate(arc, 0, 0, 0, 0, 1, 0, 0.01f, 12,
                0.8f, 0.2f, 0.4f, 1f, 1.0f, 42L,
                1, 2, 1.57f, 0.3f, 0.35f, 0.6f, 2.0f);

        // 主弧 + 2 分支 = 3 个不同 segment
        var segments = new HashSet<Integer>();
        for (var i = 0; i < arc.size(); i++) {
            segments.add(arc.segment(i));
        }
        assertEquals(3, segments.size());

        var mesh = CurveToMeshBuilder.build(arc, 8, 0.8f, 0.2f, 0.4f, 1f, 0.6f);
        // 若被缝成一根管，会多出 2 对连接（主弧→分支1、分支1→分支2）的索引
        // 3 runs：主弧(11 对) + 2 分支(各 11 对) = 33 对 × 8 × 6 = 1584
        assertEquals(33 * 8 * 6, mesh.indexCount());
    }
}
