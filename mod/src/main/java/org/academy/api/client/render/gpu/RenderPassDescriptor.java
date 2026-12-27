package org.academy.api.client.render.gpu;

import java.util.function.Supplier;

public record RenderPassDescriptor(Supplier<String> name, GpuTextureView depth) {
    public static Builder builder(Supplier<String> name) {
        return new Builder(name);
    }

    public record Builder(Supplier<String> name) {
        public RenderPassDescriptor withDepthAttachment(GpuTextureView depth) {
            return new RenderPassDescriptor(name, depth);
        }
    }

    public RenderPassDescriptor build() {
        return this;
    }
}
