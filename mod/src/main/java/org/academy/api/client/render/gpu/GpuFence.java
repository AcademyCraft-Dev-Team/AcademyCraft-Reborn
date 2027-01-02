package org.academy.api.client.render.gpu;

import static org.lwjgl.opengl.GL32C.*;

public class GpuFence implements AutoCloseable {
    private long handle;

    public GpuFence() {
        this(glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0));
    }

    GpuFence(long handle) {
        this.handle = handle;
    }

    public boolean awaitCompletion(long timeout) {
        if (handle == 0) return true;
        int result = glClientWaitSync(handle, GL_SYNC_FLUSH_COMMANDS_BIT, timeout);
        if (result == GL_WAIT_FAILED) throw new IllegalStateException("Fence wait failed");
        return result != GL_TIMEOUT_EXPIRED;
    }

    @Override
    public void close() {
        if (handle != 0) glDeleteSync(handle);
        handle = 0;
    }
}
