package org.academy.api.client.render.gpu;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

import static org.lwjgl.opengl.GL32C.*;

final class Framebuffer implements AutoCloseable {
    private final int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
    private final int previousDraw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
    private final int[] viewport = new int[4];
    private final boolean scissor = glIsEnabled(GL_SCISSOR_TEST);
    private final int id;
    final int width;
    final int height;

    Framebuffer(@Nullable GpuTexture color, @Nullable GpuTexture depth) {
        var texture = color != null ? color : Objects.requireNonNull(depth);
        width = texture.getWidth(0);
        height = texture.getHeight(0);
        glGetIntegerv(GL_VIEWPORT, viewport);
        id = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, id);
        if (color != null) glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color.id(), 0);
        if (depth != null) {
            int point = depth.getFormat().hasStencilAspect() ? GL_DEPTH_STENCIL_ATTACHMENT : GL_DEPTH_ATTACHMENT;
            glFramebufferTexture2D(GL_FRAMEBUFFER, point, GL_TEXTURE_2D, depth.id(), 0);
        }
        glDrawBuffer(color == null ? GL_NONE : GL_COLOR_ATTACHMENT0);
        glReadBuffer(color == null ? GL_NONE : GL_COLOR_ATTACHMENT0);
        int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
        if (status != GL_FRAMEBUFFER_COMPLETE) {
            close();
            throw new IllegalStateException("Incomplete framebuffer 0x" + Integer.toHexString(status));
        }
        glDisable(GL_SCISSOR_TEST);
        glViewport(0, 0, width, height);
    }

    @Override
    public void close() {
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, previousDraw);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
        glDeleteFramebuffers(id);
        glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        if (scissor) glEnable(GL_SCISSOR_TEST);
        else glDisable(GL_SCISSOR_TEST);
    }
}
