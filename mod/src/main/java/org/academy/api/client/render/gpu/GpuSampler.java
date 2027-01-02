package org.academy.api.client.render.gpu;

import java.util.OptionalDouble;

import static org.lwjgl.opengl.GL33C.*;

public class GpuSampler implements AutoCloseable {
    private int id;

    GpuSampler(int id) {
        this.id = id;
    }

    GpuSampler(AddressMode u, AddressMode v, FilterMode min, FilterMode mag, OptionalDouble maxLod) {
        this(glGenSamplers());
        int minFilter = min.value;
        if (maxLod.orElse(0) > 0) {
            minFilter = min == FilterMode.LINEAR ? GL_LINEAR_MIPMAP_LINEAR : GL_NEAREST_MIPMAP_LINEAR;
        }
        glSamplerParameteri(id, GL_TEXTURE_WRAP_S, u.value);
        glSamplerParameteri(id, GL_TEXTURE_WRAP_T, v.value);
        glSamplerParameteri(id, GL_TEXTURE_MIN_FILTER, minFilter);
        glSamplerParameteri(id, GL_TEXTURE_MAG_FILTER, mag.value);
        maxLod.ifPresent(lod -> glSamplerParameterf(id, GL_TEXTURE_MAX_LOD, (float) lod));
    }

    int id() {
        if (id == 0) throw new IllegalStateException("Sampler is closed");
        return id;
    }

    @Override
    public void close() {
        if (id != 0) glDeleteSamplers(id);
        id = 0;
    }
}
