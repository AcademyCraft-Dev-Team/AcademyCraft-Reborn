package org.academy.api.client.render.gpu;

public final class GpuTextureView implements AutoCloseable {
    private final GpuTexture texture;
    private boolean closed;

    GpuTextureView(GpuTexture texture) {
        this.texture = texture;
    }

    public GpuTexture texture() {
        if (closed) throw new IllegalStateException("Texture view is closed");
        return texture;
    }

    public int getWidth(int mipLevel) {
        return texture.getWidth(mipLevel);
    }

    public int getHeight(int mipLevel) {
        return texture.getHeight(mipLevel);
    }

    public boolean isClosed() {
        return closed || texture.isClosed();
    }

    @Override
    public void close() {
        closed = true;
    }
}
