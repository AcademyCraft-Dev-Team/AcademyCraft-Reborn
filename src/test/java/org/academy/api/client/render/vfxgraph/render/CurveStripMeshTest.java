package org.academy.api.client.render.vfxgraph.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import org.academy.api.client.render.graph.model.GraphNode;
import org.academy.api.client.render.vfxgraph.sim.CurveStripBuffer;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CurveStripMeshTest {
    @Test void additiveCurveOutputsRespectFragmentAlphaAndKeepExistingParticleBlendContracts() {
        assertEquals(BlendFunction.LIGHTNING, VfxGraphRenderer.blendFor(spec(Map.of("blend", "glow"))));
        assertEquals(BlendFunction.LIGHTNING, VfxGraphRenderer.blendFor(spec(Map.of("blend", "additive"))));
        assertEquals(BlendFunction.TRANSLUCENT, VfxGraphRenderer.blendFor(spec(Map.of())));
        var particle = RenderSpec.fromOutputNode(new GraphNode("out", "vfx.block.output_quad",
                Map.of("blend", "glow"), List.of(), 0, 0));
        assertEquals(BlendFunction.ADDITIVE, VfxGraphRenderer.blendFor(particle));
    }

    @Test void geometryUsesTheSuppliedSurfaceFrameAndCameraOnlyChangesTheOrigin() {
        var buffer = buffer();
        var spec = spec(Map.of());
        assertEquals(RenderSpec.Geometry.CURVE_STRIP, spec.geometry());
        assertEquals(6, CurveStripMesh.vertexCount(buffer, spec));
        var first = ByteBuffer.allocate(6 * CurveStripMesh.VERTEX_BYTES);
        CurveStripMesh.write(buffer, spec, WorldTransform.identity(), new Vector3f(), first);
        first.flip();
        assertEquals(0, first.getFloat());
        assertEquals(-1, first.getFloat());
        assertEquals(0, first.getFloat());
        var moved = ByteBuffer.allocate(first.capacity());
        CurveStripMesh.write(buffer, spec, WorldTransform.identity(), new Vector3f(3, 4, 5), moved);
        moved.flip();
        assertEquals(-3, moved.getFloat());
        assertEquals(-5, moved.getFloat());
        assertEquals(-5, moved.getFloat());
    }

    @Test void separateOutputsShareGeometryButApplyTheirOwnWidthColorAndGlow() {
        var core = spec(Map.of("layer", "blade"));
        var glow = spec(Map.of("blend", "glow", "width_scale", "2", "alpha_scale", ".1", "color", ".5,1,1,1"));
        assertFalse(core.feedsBloom());
        assertTrue(glow.feedsBloom());
        var data = ByteBuffer.allocate(6 * CurveStripMesh.VERTEX_BYTES);
        CurveStripMesh.write(buffer(), glow, WorldTransform.identity(), new Vector3f(), data);
        data.flip();
        assertEquals(0, data.getFloat());
        assertEquals(-2, data.getFloat());
        data.position(5 * Float.BYTES);
        assertEquals(.5f, data.getFloat());
        assertEquals(1, data.getFloat());
        assertEquals(1, data.getFloat());
        assertEquals(.1f, data.getFloat(), .0001);
        assertEquals(0, CurveStripMesh.vertexCount(buffer(), spec(Map.of("layer", "other"))));
        assertEquals(0, CurveStripMesh.vertexCount(buffer(), spec(Map.of("alpha_scale", "0"))));
    }

    @Test void optionalCrossedSectionsRetainBothFramesAndReserveTheirActualVertices() {
        var crossed = spec(Map.of("cross_sections", "2"));
        assertEquals(12, CurveStripMesh.vertexCount(buffer(), crossed));
        assertTrue(crossed.softDepth());
        var data = ByteBuffer.allocate(12 * CurveStripMesh.VERTEX_BYTES);
        CurveStripMesh.write(buffer(), crossed, WorldTransform.identity(), new Vector3f(), data);
        assertEquals(data.capacity(), data.position());
        data.flip();
        assertEquals(0, data.getFloat());
        assertEquals(-1, data.getFloat());
        assertEquals(0, data.getFloat());
        data.position(6 * CurveStripMesh.VERTEX_BYTES);
        assertEquals(0, data.getFloat());
        assertEquals(0, data.getFloat());
        assertEquals(-1, data.getFloat());
        assertEquals(2, spec(Map.of("cross_sections", "200")).curveStrip().crossSections());
        assertEquals(1, spec(Map.of("cross_sections", "0")).curveStrip().crossSections());
    }

    private static CurveStripBuffer buffer() {
        var buffer = new CurveStripBuffer();
        var strip = buffer.add(2, "blade", 1, 1, 1, 1);
        assertNotNull(strip);
        strip.set(0, new Vector3f(), new Vector3f(1, 0, 0), new Vector3f(0, 0, 1), 1, 0);
        strip.set(1, new Vector3f(10, 0, 0), new Vector3f(1, 0, 0), new Vector3f(0, 0, 1), .1f, 1);
        strip.finish();
        return buffer;
    }
    private static RenderSpec spec(Map<String, String> properties) {
        return RenderSpec.fromOutputNode(new GraphNode("out", "vfx.block.output_curve_strip", properties, List.of(), 0, 0));
    }
}
