package org.academy.api.client.render.gpu;

import com.mojang.blaze3d.vertex.VertexFormat;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

public final class SequentialBuffer implements AutoCloseable {
    private final VertexFormat.Mode mode;
    private @Nullable GpuBuffer buffer;
    private VertexFormat.IndexType type = VertexFormat.IndexType.SHORT;
    private int capacity;

    SequentialBuffer(VertexFormat.Mode mode) {
        this.mode = mode;
    }

    public GpuBuffer getBuffer(int count) {
        if (buffer != null && count <= capacity) return buffer;
        close();
        capacity = Math.max(96, count + count / 2);
        boolean quads = mode == VertexFormat.Mode.QUADS || mode == VertexFormat.Mode.LINES;
        if (quads) capacity = ((capacity + 5) / 6) * 6;
        type = VertexFormat.IndexType.least(capacity);
        var data = MemoryUtil.memAlloc(capacity * type.bytes);
        int[] order = mode == VertexFormat.Mode.LINES ? new int[]{0, 1, 2, 3, 2, 1} : new int[]{0, 1, 2, 2, 3, 0};
        try {
            for (int i = 0; i < capacity; i++) {
                int index = quads ? i / 6 * 4 + order[i % 6] : i;
                if (type == VertexFormat.IndexType.SHORT) data.putShort((short) index);
                else data.putInt(index);
            }
            buffer = Graphics.getDevice().createBuffer(() -> "Indices", GpuBuffer.USAGE_INDEX, data.flip());
            return buffer;
        } finally {
            MemoryUtil.memFree(data);
        }
    }

    public VertexFormat.IndexType type() {
        return type;
    }

    @Override
    public void close() {
        if (buffer != null) buffer.close();
        buffer = null;
    }
}
