package org.academy.api.client.render.gpu;

import static org.lwjgl.opengl.GL32C.*;

public final class GpuTexture implements AutoCloseable {
    public static final int USAGE_COPY_SRC = 1;
    public static final int USAGE_COPY_DST = 2;
    public static final int USAGE_TEXTURE_BINDING = 4;
    public static final int USAGE_RENDER_ATTACHMENT = 8;
    private final int width;
    private final int height;
    private final GpuFormat format;
    private final boolean owned;
    private int id;

    GpuTexture(int id, int width, int height, GpuFormat format, boolean owned) {
        this.id = id;
        this.width = width;
        this.height = height;
        this.format = format;
        this.owned = owned;
    }

    static GpuTexture create(GpuFormat format, int width, int height, int mips) {
        if (width < 1 || height < 1 || mips < 1) throw new IllegalArgumentException("Invalid texture dimensions");
        var texture = new GpuTexture(glGenTextures(), width, height, format, true);
        texture.allocate(mips);
        return texture;
    }

    void allocate(int mips) {
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        glBindTexture(GL_TEXTURE_2D, id);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_BASE_LEVEL, 0);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, mips - 1);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        for (int mip = 0; mip < mips; mip++) {
            glTexImage2D(GL_TEXTURE_2D, mip, format.internal, getWidth(mip), getHeight(mip), 0, format.format, format.type, 0L);
        }
        glBindTexture(GL_TEXTURE_2D, previous);
    }

    public int id() {
        if (isClosed()) throw new IllegalStateException("Texture is closed");
        return id;
    }

    public int getWidth(int mipLevel) {
        return Math.max(1, width >> mipLevel);
    }

    public int getHeight(int mipLevel) {
        return Math.max(1, height >> mipLevel);
    }

    public GpuFormat getFormat() {
        return format;
    }

    public boolean isClosed() {
        return id <= 0;
    }

    @Override
    public void close() {
        if (owned && id > 0) glDeleteTextures(id);
        id = 0;
    }
}
