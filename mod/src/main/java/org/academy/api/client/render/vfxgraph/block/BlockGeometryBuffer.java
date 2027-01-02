package org.academy.api.client.render.vfxgraph.block;

import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;

public final class BlockGeometryBuffer {
    private @Nullable BlockGeometryFrame frame;

    public void setFrame(@Nullable BlockGeometryFrame frame) {
        this.frame = frame;
    }

    public @Nullable BlockGeometryFrame frame() {
        return frame;
    }

    public @Nullable ByteBuffer @Nullable [] layerVertices() {
        return frame == null ? null : frame.layerVertices();
    }

    public int @Nullable [] layerVertexCounts() {
        return frame == null ? null : frame.layerVertexCounts();
    }

    public boolean isEmpty() {
        return frame == null || frame.isEmpty();
    }

    public int vertexCount() {
        return frame == null ? 0 : frame.vertexCount();
    }
}
