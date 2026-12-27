package org.academy.api.client.render.gpu;

import java.util.OptionalLong;

import static org.lwjgl.opengl.GL33C.*;

public final class GpuQueryPool implements AutoCloseable {
    private final int[] ids;

    GpuQueryPool(int size) {
        ids = new int[size];
        glGenQueries(ids);
    }

    void timestamp(int index) {
        glQueryCounter(ids[index], GL_TIMESTAMP);
    }

    public OptionalLong getValue(int index) {
        if (glGetQueryObjecti(ids[index], GL_QUERY_RESULT_AVAILABLE) == 0) return OptionalLong.empty();
        return OptionalLong.of(glGetQueryObjectui64(ids[index], GL_QUERY_RESULT));
    }

    @Override
    public void close() {
        glDeleteQueries(ids);
    }
}
