package org.academy.api.client.render.gpu;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public final class TransientMemory {
    private final List<GpuBuffer> buffers = new ArrayList<>();

    public GpuBufferSlice uploadGpu(ByteBuffer data, long alignment, int usage) {
        var buffer = Graphics.getDevice().createBuffer(() -> "Frame geometry", usage, data);
        buffers.add(buffer);
        return buffer.slice();
    }

    public GpuBuffer.MappedView allocateGpuMapped(long size, long alignment, int usage) {
        var buffer = Graphics.getDevice().createBuffer(() -> "Frame geometry", usage | GpuBuffer.USAGE_MAP_WRITE, size);
        buffers.add(buffer);
        return buffer.map(false, true);
    }

    void endFrame() {
        buffers.forEach(GpuBuffer::close);
        buffers.clear();
    }
}
