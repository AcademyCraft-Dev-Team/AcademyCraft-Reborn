package org.academy.api.client.render.gpu;

import org.lwjgl.system.MemoryStack;

public final class UiLightmap implements AutoCloseable {
    private final GpuTexture texture;
    private final GpuTextureView view;

    public UiLightmap() {
        var device = Graphics.getDevice();
        texture = device.createTexture("UI lightmap", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                GpuFormat.RGBA8_UNORM, 16, 16, 1, 1);
        view = device.createTextureView(texture);
        try (var stack = MemoryStack.stackPush()) {
            var bytes = stack.malloc(16 * 16 * 4);
            while (bytes.hasRemaining()) bytes.putInt(-1);
            device.createCommandEncoder().writeToTexture(texture, bytes.flip(), 0, 0, 0, 0, 16, 16);
        }
    }

    public GpuTextureView getTextureView() {
        return view;
    }

    @Override
    public void close() {
        view.close();
        texture.close();
    }
}
