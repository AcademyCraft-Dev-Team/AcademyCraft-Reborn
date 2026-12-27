package org.academy.api.client.render;

import org.academy.api.client.render.gpu.GpuBufferSlice;

public record UniformBinding(String name, GpuBufferSlice slice) {
}
