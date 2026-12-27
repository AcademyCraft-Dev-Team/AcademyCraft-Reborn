package org.academy.api.client.render.gpu;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL32C.*;

public final class GpuBuffer implements AutoCloseable {
    public static final int USAGE_COPY_DST = 1;
    public static final int USAGE_INDEX = 2;
    public static final int USAGE_MAP_READ = 4;
    public static final int USAGE_MAP_WRITE = 8;
    public static final int USAGE_UNIFORM = 16;
    public static final int USAGE_VERTEX = 32;
    public static final int USAGE_COPY_SRC = 64;

    private final long size;
    private int id;

    GpuBuffer(int usage, long size) {
        if (size <= 0) throw new IllegalArgumentException("Invalid buffer size " + size);
        this.size = size;
        id = glGenBuffers();
        int previous = glGetInteger(GL_COPY_WRITE_BUFFER);
        glBindBuffer(GL_COPY_WRITE_BUFFER, id);
        glBufferData(GL_COPY_WRITE_BUFFER, size, (usage & USAGE_MAP_READ) != 0 ? GL_STREAM_READ : GL_DYNAMIC_DRAW);
        glBindBuffer(GL_COPY_WRITE_BUFFER, previous);
    }

    int id() {
        if (isClosed()) throw new IllegalStateException("Buffer is closed");
        return id;
    }

    public long size() {
        return size;
    }

    public boolean isClosed() {
        return id == 0;
    }

    public GpuBufferSlice slice() {
        return slice(0, size);
    }

    public GpuBufferSlice slice(long offset, long length) {
        return new GpuBufferSlice(this, offset, length);
    }

    public MappedView map(long offset, long length, boolean read, boolean write) {
        var slice = slice(offset, length);
        int previous = glGetInteger(GL_COPY_WRITE_BUFFER);
        glBindBuffer(GL_COPY_WRITE_BUFFER, id());
        try {
            int flags = (read ? GL_MAP_READ_BIT : 0) | (write ? GL_MAP_WRITE_BIT : 0);
            var bytes = glMapBufferRange(GL_COPY_WRITE_BUFFER, slice.offset(), slice.length(), flags);
            if (bytes == null) throw new IllegalStateException("Could not map " + length + " bytes");
            return new MappedView(bytes);
        } finally {
            glBindBuffer(GL_COPY_WRITE_BUFFER, previous);
        }
    }

    public MappedView map(boolean read, boolean write) {
        return map(0, size, read, write);
    }

    @Override
    public void close() {
        if (id != 0) glDeleteBuffers(id);
        id = 0;
    }

    public final class MappedView implements AutoCloseable {
        private final ByteBuffer bytes;
        private boolean mapped = true;

        private MappedView(ByteBuffer bytes) {
            this.bytes = bytes;
        }

        public ByteBuffer data() {
            if (!mapped) throw new IllegalStateException("Buffer is not mapped");
            return bytes;
        }

        @Override
        public void close() {
            if (!mapped) return;
            mapped = false;
            int previous = glGetInteger(GL_COPY_WRITE_BUFFER);
            glBindBuffer(GL_COPY_WRITE_BUFFER, id());
            boolean valid = glUnmapBuffer(GL_COPY_WRITE_BUFFER);
            glBindBuffer(GL_COPY_WRITE_BUFFER, previous);
            if (!valid) throw new IllegalStateException("Mapped buffer contents lost");
        }
    }
}
