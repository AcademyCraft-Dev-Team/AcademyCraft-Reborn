package org.academy.api.client.render.gpu;

public interface DynamicGpuDataStorage<T extends DynamicGpuData> extends AutoCloseable {
    GpuBufferSlice writeData(T data);
    void endFrame();
    @Override void close();
}
