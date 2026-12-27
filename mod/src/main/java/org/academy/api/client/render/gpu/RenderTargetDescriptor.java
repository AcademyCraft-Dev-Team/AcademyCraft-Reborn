package org.academy.api.client.render.gpu;

import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

public record RenderTargetDescriptor(int width, int height, TextureProperties color, @Nullable TextureProperties depth) {
    public record TextureProperties(Vector4f clear, GpuFormat format) {}
}
