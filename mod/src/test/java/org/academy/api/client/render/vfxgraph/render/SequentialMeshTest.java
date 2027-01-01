package org.academy.api.client.render.vfxgraph.render;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import org.academy.api.client.render.graph.model.GraphNode;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SequentialMeshTest {
    private static RenderSpec output(String type) {
        return RenderSpec.fromOutputNode(new GraphNode("test", "vfx.block.output_" + type,
                Map.of(), List.of(), 0, 0));
    }

    @Test
    void ringsAndCubeUseCompleteFaces() {
        var ring = VfxGraphRenderer.distortionMesh(1);
        assertEquals(4, ring.vertices());
        assertEquals(6, ring.indices());
        assertEquals(12, VfxGraphRenderer.distortionMesh(2).indices());
        assertEquals(36, VfxGraphRenderer.shapeMesh(24 * 12).indices());
        assertThrows(IllegalArgumentException.class, () -> ring.validate(79));
        assertThrows(IllegalArgumentException.class, () -> VfxGraphRenderer.shapeMesh(3 * 12));
    }

    @Test
    void oneAndSevenSegmentsUseMatchingTopologyAndByteRanges() {
        var buffer = new ParticleBuffer();
        int particle = buffer.spawn();
        buffer.setSize(particle, 1);
        buffer.pushTrail(particle, 0, 0, -2);
        for (int segments = 1; segments <= 7; segments++) {
            buffer.pushTrail(particle, segments, 0, -2);
            var line = VfxGraphRenderer.trailMesh(buffer, output("line"));
            var ribbon = VfxGraphRenderer.trailMesh(buffer, output("ribbon"));
            assertEquals(PrimitiveTopology.DEBUG_LINES, line.topology());
            assertEquals(segments * 2, line.indices());
            assertEquals(4 * segments, ribbon.vertices());
            assertEquals(6 * segments, ribbon.indices());
            for (var type : List.of("line", "ribbon")) {
                var spec = output(type);
                var mesh = VfxGraphRenderer.trailMesh(buffer, spec);
                var out = ByteBuffer.allocate(mesh.bytes());
                var camera = new GraphCamera(new Vector3f(10, 20, 30), new Matrix4f().rotateZ(0.7f), new Matrix4f());
                var transform = new WorldTransform(camera.position(), new Quaternionf(), 2);
                VfxGraphRenderer.writeTrail(buffer, camera, out, transform, spec);
                mesh.validate(out.position());
                assertEquals(2 * segments, out.getFloat(0));
                assertEquals(-4, out.getFloat(8));
                if (type.equals("ribbon")) {
                    assertEquals(2, Math.abs(out.getFloat(4) - out.getFloat(32)), 0.00001f);
                }
            }
        }
    }
}
