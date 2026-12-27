package org.academy.api.client.render.gpu;

import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;

public final class ProjectionMatrixBuffer implements AutoCloseable {
    private final GpuBuffer buffer;

    public ProjectionMatrixBuffer(String label) {
        buffer = Graphics.getDevice().createBuffer(() -> label, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 64);
    }

    public GpuBufferSlice getBuffer(Projection projection) {
        return getBuffer(projection.matrix);
    }

    public GpuBufferSlice getBuffer(Matrix4fc matrix) {
        try (var stack = MemoryStack.stackPush()) {
            var bytes = Std140Builder.onStack(stack, 64).putMat4f(matrix).get();
            Graphics.getDevice().createCommandEncoder().writeToBuffer(buffer.slice(), bytes);
        }
        return buffer.slice();
    }

    @Override
    public void close() {
        buffer.close();
    }
}
