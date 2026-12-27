package org.academy.api.client.render.gpu;

import static org.lwjgl.opengl.GL32C.*;

public final class GpuFence implements AutoCloseable {
    private long handle = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);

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
