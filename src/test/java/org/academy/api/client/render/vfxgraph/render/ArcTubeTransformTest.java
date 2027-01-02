package org.academy.api.client.render.vfxgraph.render;

import org.academy.api.client.render.graph.model.GraphNode;
import org.academy.api.client.render.vfxgraph.arc.ArcBuffer;
import org.academy.api.client.render.vfxgraph.arc.BlenderArcCurves;
import org.academy.api.client.render.vfxgraph.arc.CurveToMeshBuilder;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 电弧管顶点烘焙（M22-Rev2）：WorldTransform + overall_scale + 相机相对坐标。
 * 视图为纯旋转矩阵，平移必须写进顶点——此前未烘焙导致编辑器缩放/移动对 arc 无效。
 *
 * <p>注意：LWJGL {@code BufferUtils} 创建的缓冲为 LITTLE_ENDIAN，{@code duplicate()} 会重置为
 * BIG_ENDIAN 导致读浮点错位，故测试直接用 {@code mesh.vertexBuffer()}（不复制）。</p>
 */
class ArcTubeTransformTest {

    private static ArcBuffer twoPointTube() {
        var curves = new ArcBuffer();
        var arc = curves.add();
        arc.addPoint(0f, 0f, 0f, 0.01f, 0);
        arc.addPoint(0f, 1f, 0f, 0.01f, 0);
        arc.setColor(1f, 0.5f, 0.2f, 1f);
        return curves;
    }

    private static ByteBuffer local() {
        return CurveToMeshBuilder.build(twoPointTube().arc(0), 4, 1f, 0.5f, 0.2f, 1f, 0.6f).vertexBuffer();
    }

    private static RenderSpec spec(float scale) {
        return RenderSpec.fromOutputNode(new GraphNode("tube", "vfx.block.output_arc",
                Map.of("segments", "4", "overall_scale", Float.toString(scale)), List.of(), 0f, 0f));
    }

    private static ByteBuffer baked(Vector3f camera, WorldTransform transform, float scale) {
        var vertices = ByteBuffer.allocateDirect(8 * CurveToMeshBuilder.VERTEX_STRIDE).order(ByteOrder.nativeOrder());
        VfxGraphRenderer.writeArcMesh(twoPointTube(), spec(scale), camera, transform, vertices, ByteBuffer.allocate(24 * 4));
        return vertices.flip();
    }

    /**
     * 顶点 i 的位置（读取烘焙后的 buffer）。
     */
    private static float[] firstPosition(ByteBuffer buf) {
        return new float[]{buf.getFloat(0), buf.getFloat(4), buf.getFloat(8)};
    }

    private static float[] firstNormal(ByteBuffer buf) {
        return new float[]{buf.getFloat(12), buf.getFloat(16), buf.getFloat(20)};
    }

    private static void assertVec(float[] expected, float[] actual, float eps) {
        assertEquals(expected[0], actual[0], eps);
        assertEquals(expected[1], actual[1], eps);
        assertEquals(expected[2], actual[2], eps);
    }

    @Test
    void identityAndZeroCamPosLeavesPositionsUnchanged() {
        var before = firstPosition(local());
        var buf = baked(new Vector3f(), WorldTransform.identity(), 1f);
        assertVec(before, firstPosition(buf), 1e-6f);
    }

    @Test
    void cameraTranslationIsBakedIntoVertices() {
        var before = firstPosition(local());
        // 相机在 (3,4,5)：顶点应变为 world - camPos
        var buf = baked(new Vector3f(3f, 4f, 5f), WorldTransform.identity(), 1f);
        var after = firstPosition(buf);
        assertEquals(before[0] - 3f, after[0], 1e-5f);
        assertEquals(before[1] - 4f, after[1], 1e-5f);
        assertEquals(before[2] - 5f, after[2], 1e-5f);
    }

    @Test
    void overallScaleScalesLocalGeometry() {
        var before = firstPosition(local());
        var buf = baked(new Vector3f(), WorldTransform.identity(), 2f);
        assertVec(new float[]{before[0] * 2, before[1] * 2, before[2] * 2}, firstPosition(buf), 1e-5f);
    }

    @Test
    void worldTransformTranslateShiftsThenCamPosSubtracts() {
        var before = firstPosition(local());
        var t = new WorldTransform(new Vector3f(10f, 20f, 30f), new Quaternionf(), 1f);
        var buf = baked(new Vector3f(), t, 1f);
        var after = firstPosition(buf);
        assertEquals(before[0] + 10f, after[0], 1e-5f);
        assertEquals(before[1] + 20f, after[1], 1e-5f);
        assertEquals(before[2] + 30f, after[2], 1e-5f);
    }

    @Test
    void overallScaleAndWorldTransformCompose() {
        var before = firstPosition(local());
        var t = new WorldTransform(new Vector3f(5f, 0f, 5f), new Quaternionf(), 1f);
        var buf = baked(new Vector3f(1f, 1f, 1f), t, 3f);
        // expected = apply(k * local) - camPos，k=overall_scale
        var expected = new float[3];
        t.apply(before[0] * 3f, before[1] * 3f, before[2] * 3f, expected);
        expected[0] -= 1f;
        expected[1] -= 1f;
        expected[2] -= 1f;
        assertVec(expected, firstPosition(buf), 1e-4f);
    }

    @Test
    void rotatedTransformRotatesNormals() {
        var beforeN = firstNormal(local());
        // 绕 X 轴 90°
        var rot = new Quaternionf().rotateX((float) Math.PI / 2f);
        var t = new WorldTransform(new Vector3f(), rot, 1f);
        var buf = baked(new Vector3f(), t, 1f);
        var expected = new float[3];
        t.applyDirection(beforeN[0], beforeN[1], beforeN[2], expected);
        var len = (float) Math.sqrt(expected[0] * expected[0] + expected[1] * expected[1] + expected[2] * expected[2]);
        expected[0] /= len;
        expected[1] /= len;
        expected[2] /= len;
        assertVec(expected, firstNormal(buf), 1e-4f);
    }

    @Test
    void allRingsAndCapsPreserveLocalMeshDataThroughWorldTransform() {
        var curves = twoPointTube();
        var arc = curves.arc(0);
        arc.setEndCap(true);
        arc.addPoint(-4, 3, 1, .22f, 1, 1);
        arc.addPoint(7, 2, 9, .07f, 2, 2);
        arc.addPoint(7, 2, 9, .17f, 1, 2);
        var light = BlenderArcCurves.sample(BlenderArcCurves.FLICKER, 0f);
        var local = CurveToMeshBuilder.build(arc, 4, light, .5f * light,
                .2f * light, 1f, .6f);
        var camera = new Vector3f(23.7f, 15, 1);
        var scratch = new float[3];
        for (float scale : new float[]{-2f, 0f, 1.75f}) {
            var transform = new WorldTransform(new Vector3f(5, 6, 7), new Quaternionf().rotateYXZ(.2f, -.5f, 1), scale);
            var vertices = ByteBuffer.allocateDirect(local.vertexBytes()).order(ByteOrder.nativeOrder());
            var indices = ByteBuffer.allocateDirect(local.indexCount() * 4).order(ByteOrder.nativeOrder());
            VfxGraphRenderer.writeArcMesh(curves, spec(.8f), camera, transform, vertices, indices);
            assertEquals(vertices.capacity(), vertices.position());
            assertEquals(indices.capacity(), indices.position());
            vertices.flip();
            indices.flip();
            for (int index : local.indices()) assertEquals(index, indices.getInt());
            var source = local.vertexBuffer().rewind();
            for (int i = 0; i < local.vertexCount(); i++) {
                transform.apply(source.getFloat() * .8f, source.getFloat() * .8f, source.getFloat() * .8f, scratch);
                assertEquals(scratch[0] - camera.x, vertices.getFloat());
                assertEquals(scratch[1] - camera.y, vertices.getFloat());
                assertEquals(scratch[2] - camera.z, vertices.getFloat());
                float nx = source.getFloat(), ny = source.getFloat(), nz = source.getFloat();
                transform.applyDirection(nx, ny, nz, scratch);
                float length = (float) Math.sqrt(scratch[0] * scratch[0] + scratch[1] * scratch[1] + scratch[2] * scratch[2]);
                assertEquals(length > 1e-6f ? scratch[0] / length : nx, vertices.getFloat());
                assertEquals(length > 1e-6f ? scratch[1] / length : ny, vertices.getFloat());
                assertEquals(length > 1e-6f ? scratch[2] / length : nz, vertices.getFloat());
                for (int k = 0; k < 6; k++) assertEquals(source.getFloat(), vertices.getFloat());
            }
        }
    }
}
