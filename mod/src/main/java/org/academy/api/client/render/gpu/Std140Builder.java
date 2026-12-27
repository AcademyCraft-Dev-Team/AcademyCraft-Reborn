package org.academy.api.client.render.gpu;

import org.joml.Matrix4fc;
import org.joml.Vector2fc;
import org.joml.Vector3fc;
import org.joml.Vector4fc;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class Std140Builder {
    private final ByteBuffer bytes;

    private Std140Builder(ByteBuffer buffer) {
        bytes = buffer.slice().order(ByteOrder.nativeOrder());
    }

    public static Std140Builder onStack(MemoryStack stack, int size) {
        return intoBuffer(stack.calloc(size));
    }

    public static Std140Builder intoBuffer(ByteBuffer buffer) {
        return new Std140Builder(buffer);
    }

    private void align(int alignment) {
        bytes.position(Std140SizeCalculator.align(bytes.position(), alignment));
    }

    public Std140Builder putInt(int value) {
        align(4);
        bytes.putInt(value);
        return this;
    }

    public Std140Builder putFloat(float value) {
        align(4);
        bytes.putFloat(value);
        return this;
    }

    public Std140Builder putVec2(float x, float y) {
        align(8);
        bytes.putFloat(x).putFloat(y);
        return this;
    }

    public Std140Builder putVec2(Vector2fc vector) {
        return putVec2(vector.x(), vector.y());
    }

    public Std140Builder putVec3(float x, float y, float z) {
        align(16);
        bytes.putFloat(x).putFloat(y).putFloat(z);
        return this;
    }

    public Std140Builder putVec3(Vector3fc vector) {
        return putVec3(vector.x(), vector.y(), vector.z());
    }

    public Std140Builder putVec4(float x, float y, float z, float w) {
        align(16);
        bytes.putFloat(x).putFloat(y).putFloat(z).putFloat(w);
        return this;
    }

    public Std140Builder putVec4(Vector4fc vector) {
        return putVec4(vector.x(), vector.y(), vector.z(), vector.w());
    }

    public Std140Builder putMat4f(Matrix4fc matrix) {
        align(16);
        matrix.get(bytes);
        bytes.position(bytes.position() + 64);
        return this;
    }

    public ByteBuffer get() {
        return bytes.duplicate().order(bytes.order()).flip();
    }
}
