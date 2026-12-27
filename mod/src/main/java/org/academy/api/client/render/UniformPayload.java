package org.academy.api.client.render;

import org.academy.api.client.render.gpu.DynamicGpuData;

public record UniformPayload<T extends DynamicGpuData>(
        String name, Class<T> type, T data, int size
) {
}
