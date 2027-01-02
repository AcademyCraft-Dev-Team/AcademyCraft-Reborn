package org.academy.api.client.render.gpu;

import static org.lwjgl.opengl.GL32C.*;

public enum GpuFormat {
    RGBA8_SNORM(GL_RGBA8_SNORM, GL_RGBA, GL_BYTE, 4, 4),
    RGBA8_UNORM(GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE, 4, 4),
    R8_UNORM(GL_R8, GL_RED, GL_UNSIGNED_BYTE, 1, 1),
    RG16_SINT(GL_RG16I, GL_RG_INTEGER, GL_SHORT, 2, 4),
    R32_FLOAT(GL_R32F, GL_RED, GL_FLOAT, 1, 4),
    RG32_FLOAT(GL_RG32F, GL_RG, GL_FLOAT, 2, 8),
    RGB32_FLOAT(GL_RGB32F, GL_RGB, GL_FLOAT, 3, 12),
    RGBA16_FLOAT(GL_RGBA16F, GL_RGBA, GL_HALF_FLOAT, 4, 8),
    RGBA32_FLOAT(GL_RGBA32F, GL_RGBA, GL_FLOAT, 4, 16),
    D32_FLOAT(GL_DEPTH_COMPONENT32F, GL_DEPTH_COMPONENT, GL_FLOAT, 1, 4),
    D32_FLOAT_S8_UINT(GL_DEPTH32F_STENCIL8, GL_DEPTH_STENCIL, GL_FLOAT_32_UNSIGNED_INT_24_8_REV, 2, 8);

    final int internal;
    final int format;
    final int type;
    final int components;
    final int bytes;

    GpuFormat(int internal, int format, int type, int components, int bytes) {
        this.internal = internal;
        this.format = format;
        this.type = type;
        this.components = components;
        this.bytes = bytes;
    }

    public boolean hasDepthAspect() {
        return format == GL_DEPTH_COMPONENT || format == GL_DEPTH_STENCIL;
    }

    public boolean hasStencilAspect() {
        return format == GL_DEPTH_STENCIL;
    }

    public int pixelSize() {
        return bytes;
    }
}
