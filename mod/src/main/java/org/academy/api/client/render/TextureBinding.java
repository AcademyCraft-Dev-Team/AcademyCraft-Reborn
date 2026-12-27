package org.academy.api.client.render;

import org.academy.api.client.render.gpu.GpuSampler;
import org.academy.api.client.render.gpu.GpuTextureView;

public record TextureBinding(String name, GpuTextureView view, GpuSampler sampler) {
}
