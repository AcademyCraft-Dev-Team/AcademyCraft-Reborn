package org.academy.api.client.render.state;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.block.model.BakedQuad;
import org.joml.Vector3f;

public final class QuadData {
    public static final int STRIDE = DefaultVertexFormat.BLOCK.getVertexSize() / Integer.BYTES;

    private QuadData() {}

    public static Vector3f position(BakedQuad quad, int vertex) {
        int[] data = quad.getVertices();
        int base = vertex * STRIDE;
        return new Vector3f(Float.intBitsToFloat(data[base]), Float.intBitsToFloat(data[base + 1]), Float.intBitsToFloat(data[base + 2]));
    }

    public static long pack(float u, float v) {
        return Integer.toUnsignedLong(Float.floatToRawIntBits(u)) | (long) Float.floatToRawIntBits(v) << 32;
    }

    public static float unpackU(long uv) {
        return Float.intBitsToFloat((int) uv);
    }

    public static float unpackV(long uv) {
        return Float.intBitsToFloat((int) (uv >>> 32));
    }

    public static float u(BakedQuad quad, int vertex) {
        return Float.intBitsToFloat(quad.getVertices()[vertex * STRIDE + 4]);
    }

    public static float v(BakedQuad quad, int vertex) {
        return Float.intBitsToFloat(quad.getVertices()[vertex * STRIDE + 5]);
    }
}
