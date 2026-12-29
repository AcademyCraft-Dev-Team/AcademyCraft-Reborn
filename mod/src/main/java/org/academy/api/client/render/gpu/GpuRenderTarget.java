package org.academy.api.client.render.gpu;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import static org.lwjgl.opengl.GL32C.*;

final class GpuRenderTarget extends TextureTarget {
    final GpuFormat color;

    GpuRenderTarget(int width, int height, GpuFormat color, @Nullable GpuFormat depth) {
        super(Math.max(1, width), Math.max(1, height), depth != null, Minecraft.ON_OSX);
        this.color = color;
        if (depth != null && depth.hasStencilAspect()) enableStencil();
        else allocateColor();
    }

    @Override
    public void resize(int width, int height, boolean checkError) {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(() -> resize(width, height, checkError));
            return;
        }
        try (var ignoredPrevious = new Bindings()) {
            super.resize(width, height, checkError);
            if (color != null) allocateColor();
        }
    }

    private void allocateColor() {
        if (color != GpuFormat.RGBA8_UNORM) {
            try (var texture = new GpuTexture(getColorTextureId(), width, height, color, false)) {
                texture.allocate(1);
            }
        }
    }

    @Override
    public void copyDepthFrom(RenderTarget source) {
        RenderSystem.assertOnRenderThreadOrInit();
        int read = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        int draw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            super.copyDepthFrom(source);
        } finally {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, read);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, draw);
        }
    }

    @Override
    public void destroyBuffers() {
        try (var ignoredPrevious = new Bindings()) {
            super.destroyBuffers();
        }
    }

    private final class Bindings implements AutoCloseable {
        private final int target = frameBufferId;
        private final int read = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        private final int draw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        private final int texture = glGetInteger(GL_TEXTURE_BINDING_2D);
        private final int oldColor = colorTextureId;
        private final int oldDepth = depthBufferId;
        private final boolean depth = glIsEnabled(GL_DEPTH_TEST);
        private final int[] viewport = new int[4];
        private final float[] clear = new float[4];
        private final double clearDepth = glGetDouble(GL_DEPTH_CLEAR_VALUE);

        private Bindings() {
            glGetIntegerv(GL_VIEWPORT, viewport);
            glGetFloatv(GL_COLOR_CLEAR_VALUE, clear);
        }

        @Override
        public void close() {
            int replacement = Math.max(0, frameBufferId);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, read == target ? replacement : read);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, draw == target ? replacement : draw);
            GlStateManager._viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            GlStateManager._clearColor(clear[0], clear[1], clear[2], clear[3]);
            GlStateManager._clearDepth(clearDepth);
            if (depth) GlStateManager._enableDepthTest();
            else GlStateManager._disableDepthTest();
            if (texture == oldColor) GlStateManager._bindTexture(Math.max(0, colorTextureId));
            else if (texture == oldDepth) GlStateManager._bindTexture(Math.max(0, depthBufferId));
            else GlStateManager._bindTexture(texture);
        }
    }
}
