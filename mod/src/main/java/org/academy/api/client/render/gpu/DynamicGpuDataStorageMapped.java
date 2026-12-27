package org.academy.api.client.render.gpu;

import org.lwjgl.system.MemoryStack;

import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.opengl.GL32C.*;

public final class DynamicGpuDataStorageMapped<T extends DynamicGpuData> implements DynamicGpuDataStorage<T> {
    private final List<GpuBuffer> pages = new ArrayList<>();
    private final int count;
    private final int usage;
    private final int stride;
    private final int size;
    private int cursor;

    public DynamicGpuDataStorageMapped(String name, int size, int usage, int count) {
        this.size = Std140SizeCalculator.align(size, 16);
        this.stride = Std140SizeCalculator.align(this.size, glGetInteger(GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT));
        this.count = Math.max(64, count);
        this.usage = usage;
    }

    @Override
    public GpuBufferSlice writeData(T data) {
        int page = cursor / count;
        if (page >= pages.size()) pages.add(new GpuBuffer(usage, (long) stride * count));
        var slice = pages.get(page).slice((long) stride * (cursor++ % count), size);
        try (var stack = MemoryStack.stackPush()) {
            var buffer = stack.calloc(size);
            data.write(buffer);
            Graphics.getDevice().createCommandEncoder().writeToBuffer(slice, buffer.clear());
        }
        return slice;
    }

    @Override
    public void endFrame() {
        cursor = 0;
    }

    @Override
    public void close() {
        pages.forEach(GpuBuffer::close);
        pages.clear();
        cursor = 0;
    }
}
