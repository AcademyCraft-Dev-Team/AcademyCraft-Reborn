package org.academy.api.client.render.vfxgraph.render;

import org.academy.api.client.render.vfxgraph.curve.TubeCurve;
import org.academy.api.client.render.vfxgraph.curve.CurveToMeshBuilder;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 电弧管顶点烘焙（M22-Rev2）：WorldTransform + overall_scale + 相机相对坐标。
 * 视图为纯旋转矩阵，平移必须写进顶点——此前未烘焙导致编辑器缩放/移动对 arc 无效。
 *
 * <p>注意：LWJGL {@code BufferUtils} 创建的缓冲为 LITTLE_ENDIAN，{@code duplicate()} 会重置为
 * BIG_ENDIAN 导致读浮点错位，故测试直接用 {@code mesh.vertexBuffer()}（不复制）。</p>
 */
class ArcTubeTransformTest {

    private static CurveToMeshBuilder.MeshData twoPointTube() {
        var arc = new TubeCurve();
        arc.addPoint(0f, 0f, 0f, 0.01f, 0);
        arc.addPoint(0f, 1f, 0f, 0.01f, 0);
        arc.setColor(1f, 0.5f, 0.2f, 1f);
        return CurveToMeshBuilder.build(arc, 4, 1f, 0.5f, 0.2f, 1f, 0.6f);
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
        var mesh = twoPointTube();
        var buf = mesh.vertexBuffer();
        var before = firstPosition(buf);
        VfxGraphRenderer.transformArcTubeVertices(buf, mesh.vertexCount(),
                new Vector3f(), WorldTransform.identity(), 1f);
        assertVec(before, firstPosition(buf), 1e-6f);
    }

    @Test
    void cameraTranslationIsBakedIntoVertices() {
        var mesh = twoPointTube();
        var buf = mesh.vertexBuffer();
        var before = firstPosition(buf);
        // 相机在 (3,4,5)：顶点应变为 world - camPos
        VfxGraphRenderer.transformArcTubeVertices(buf, mesh.vertexCount(),
                new Vector3f(3f, 4f, 5f), WorldTransform.identity(), 1f);
        var after = firstPosition(buf);
        assertEquals(before[0] - 3f, after[0], 1e-5f);
        assertEquals(before[1] - 4f, after[1], 1e-5f);
        assertEquals(before[2] - 5f, after[2], 1e-5f);
    }

    @Test
    void overallScaleScalesLocalGeometry() {
        var mesh = twoPointTube();
        var buf = mesh.vertexBuffer();
        var before = firstPosition(buf);
        VfxGraphRenderer.transformArcTubeVertices(buf, mesh.vertexCount(),
                new Vector3f(), WorldTransform.identity(), 2f);
        assertVec(new float[]{before[0] * 2, before[1] * 2, before[2] * 2}, firstPosition(buf), 1e-5f);
    }

    @Test
    void worldTransformTranslateShiftsThenCamPosSubtracts() {
        var mesh = twoPointTube();
        var buf = mesh.vertexBuffer();
        var before = firstPosition(buf);
        var t = new WorldTransform(new Vector3f(10f, 20f, 30f), new Quaternionf(), 1f);
        VfxGraphRenderer.transformArcTubeVertices(buf, mesh.vertexCount(),
                new Vector3f(0f, 0f, 0f), t, 1f);
        var after = firstPosition(buf);
        assertEquals(before[0] + 10f, after[0], 1e-5f);
        assertEquals(before[1] + 20f, after[1], 1e-5f);
        assertEquals(before[2] + 30f, after[2], 1e-5f);
    }

    @Test
    void overallScaleAndWorldTransformCompose() {
        var mesh = twoPointTube();
        var buf = mesh.vertexBuffer();
        var before = firstPosition(buf);
        var t = new WorldTransform(new Vector3f(5f, 0f, 5f), new Quaternionf(), 1f);
        VfxGraphRenderer.transformArcTubeVertices(buf, mesh.vertexCount(),
                new Vector3f(1f, 1f, 1f), t, 3f);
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
        var mesh = twoPointTube();
        var buf = mesh.vertexBuffer();
        var beforeN = firstNormal(buf);
        // 绕 X 轴 90°
        var rot = new Quaternionf().rotateX((float) Math.PI / 2f);
        var t = new WorldTransform(new Vector3f(), rot, 1f);
        VfxGraphRenderer.transformArcTubeVertices(buf, mesh.vertexCount(),
                new Vector3f(), t, 1f);
        var expected = new float[3];
        t.applyDirection(beforeN[0], beforeN[1], beforeN[2], expected);
        var len = (float) Math.sqrt(expected[0] * expected[0] + expected[1] * expected[1] + expected[2] * expected[2]);
        expected[0] /= len;
        expected[1] /= len;
        expected[2] /= len;
        assertVec(expected, firstNormal(buf), 1e-4f);
    }
}
