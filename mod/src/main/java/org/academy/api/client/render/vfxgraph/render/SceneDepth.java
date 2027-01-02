package org.academy.api.client.render.vfxgraph.render;

import org.academy.api.client.render.gpu.GpuFormat;
import org.academy.api.client.render.gpu.GpuTexture;
import org.academy.api.client.render.gpu.GpuTextureView;
import org.academy.api.client.render.gpu.Graphics;
import org.academy.api.client.render.vfxgraph.runtime.VfxCleanup;
import org.jspecify.annotations.Nullable;

/**
 * 场景深度拷贝（M21 soft particles）：把当前深度附件拷到可采样的离屏纹理，
 * 供 billboard 片元着色器做 soft particles（近表面软化），避免采样渲染目标附件的反馈风险。
 * 大小/格式变化时自动重建；格式跟随源深度（D32_FLOAT / D24_UNORM_S8_UINT 等）。
 */
public final class SceneDepth {
    private @Nullable GpuTexture texture;
    private @Nullable GpuTextureView view;
    private int width;
    private int height;
    private @Nullable GpuFormat format;

    private static void release(@Nullable GpuTextureView view, @Nullable GpuTexture texture) {
        var failures = new VfxCleanup();
        if (view != null) failures.attempt(view::close);
        if (texture != null) failures.attempt(texture::close);
        failures.finish();
    }

    /**
     * 把深度附件拷贝到 scratch（大小/格式变化时重建）。必须在 render pass 外调用。
     */
    public void copyFrom(GpuTextureView depth) {
        var source = depth.texture();
        var w = source.getWidth(0);
        var h = source.getHeight(0);
        var device = Graphics.getDevice();
        if (texture != null && view != null && w == width && h == height && format == source.getFormat()) {
            device.createCommandEncoder().copyTextureToTexture(source, texture, 0, 0, 0, 0, 0, w, h);
            return;
        }
        var nextFormat = source.getFormat();
        var next = device.createTexture(
                () -> "VfxGraph SceneDepth",
                GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_TEXTURE_BINDING,
                nextFormat, w, h, 1, 1);
        @Nullable GpuTextureView nextView = null;
        try {
            nextView = device.createTextureView(next);
            device.createCommandEncoder().copyTextureToTexture(source, next, 0, 0, 0, 0, 0, w, h);
        } catch (RuntimeException | Error failure) {
            try {
                release(nextView, next);
            } catch (RuntimeException | Error cleanup) {
                if (failure != cleanup) failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        var previousView = view;
        var previousTexture = texture;
        texture = next;
        view = nextView;
        width = w;
        height = h;
        format = nextFormat;
        release(previousView, previousTexture);
    }

    @Nullable
    public GpuTextureView view() {
        return view;
    }

    public void close() {
        var previousView = view;
        var previousTexture = texture;
        texture = null;
        view = null;
        release(previousView, previousTexture);
    }
}
