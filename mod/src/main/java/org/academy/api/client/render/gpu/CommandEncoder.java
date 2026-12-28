package org.academy.api.client.render.gpu;

import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL32C.*;

public final class CommandEncoder {
    private final TransientMemory transientMemory = new TransientMemory();

    public TransientMemory transientMemory() {
        return transientMemory;
    }

    public GpuFence createFence() {
        return new GpuFence();
    }

    public void writeTimestamp(GpuQueryPool pool, int index) {
        pool.timestamp(index);
    }

    public void writeToBuffer(GpuBufferSlice slice, ByteBuffer bytes) {
        if (bytes.remaining() > slice.length()) throw new IndexOutOfBoundsException("Buffer upload exceeds slice");
        int previous = glGetInteger(GL_COPY_WRITE_BUFFER);
        glBindBuffer(GL_COPY_WRITE_BUFFER, slice.buffer().id());
        try {
            glBufferSubData(GL_COPY_WRITE_BUFFER, slice.offset(), bytes);
        } finally {
            glBindBuffer(GL_COPY_WRITE_BUFFER, previous);
        }
    }

    public void writeToTexture(GpuTexture texture, ByteBuffer bytes, int mip, int layer, int x, int y, int width, int height) {
        if (layer != 0) throw new IllegalArgumentException("Expected a 2D texture");
        var format = texture.getFormat();
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        int alignment = glGetInteger(GL_UNPACK_ALIGNMENT);
        int row = glGetInteger(GL_UNPACK_ROW_LENGTH);
        int skipRows = glGetInteger(GL_UNPACK_SKIP_ROWS);
        int skipPixels = glGetInteger(GL_UNPACK_SKIP_PIXELS);
        glBindTexture(GL_TEXTURE_2D, texture.id());
        try {
            glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            glTexSubImage2D(GL_TEXTURE_2D, mip, x, y, width, height, format.format, format.type, bytes);
        } finally {
            glPixelStorei(GL_UNPACK_ALIGNMENT, alignment);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, row);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, skipRows);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, skipPixels);
            glBindTexture(GL_TEXTURE_2D, previous);
        }
    }

    public void copyTextureToBuffer(GpuTexture source, GpuBuffer destination, long offset, Runnable callback, int mip) {
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        int previousBuffer = glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING);
        int alignment = glGetInteger(GL_PACK_ALIGNMENT);
        var format = source.getFormat();
        if (offset + (long) source.getWidth(mip) * source.getHeight(mip) * format.bytes > destination.size()) {
            throw new IndexOutOfBoundsException("Texture exceeds buffer capacity");
        }
        glBindTexture(GL_TEXTURE_2D, source.id());
        glBindBuffer(GL_PIXEL_PACK_BUFFER, destination.id());
        try {
            glPixelStorei(GL_PACK_ALIGNMENT, 1);
            glGetTexImage(GL_TEXTURE_2D, mip, format.format, format.type, offset);
        } finally {
            glPixelStorei(GL_PACK_ALIGNMENT, alignment);
            glBindBuffer(GL_PIXEL_PACK_BUFFER, previousBuffer);
            glBindTexture(GL_TEXTURE_2D, previous);
        }
        callback.run();
    }

    public void copyTextureToTexture(GpuTexture source, GpuTexture destination, int mip,
                                     int targetX, int targetY, int sourceX, int sourceY, int width, int height) {
        boolean depth = source.getFormat().hasDepthAspect();
        try (var ignoredRead = new Framebuffer(depth ? null : source, depth ? source : null)) {
            int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
            glBindTexture(GL_TEXTURE_2D, destination.id());
            glCopyTexSubImage2D(GL_TEXTURE_2D, mip, targetX, targetY, sourceX, sourceY, width, height);
            glBindTexture(GL_TEXTURE_2D, previous);
        }
    }

    public void clearColorTexture(GpuTexture color, Vector4fc value) {
        try (var ignoredFramebuffer = new Framebuffer(color, null)) {
            clear(value, OptionalDouble.empty(), false);
        }
    }

    public void clearDepthTexture(GpuTexture depth, double value) {
        try (var ignoredFramebuffer = new Framebuffer(null, depth)) {
            clear(null, OptionalDouble.of(value), depth.getFormat().hasStencilAspect());
        }
    }

    public void clearColorAndDepthTextures(GpuTexture color, Vector4fc clear, GpuTexture depth, double value) {
        try (var ignoredFramebuffer = new Framebuffer(color, depth)) {
            clear(clear, OptionalDouble.of(value), depth.getFormat().hasStencilAspect());
        }
    }

    private void clear(@Nullable Vector4fc color, OptionalDouble depth, boolean stencil) {
        try (var stack = MemoryStack.stackPush()) {
            if (color != null) {
                var mask = stack.malloc(4);
                glGetBooleanv(GL_COLOR_WRITEMASK, mask);
                glColorMask(true, true, true, true);
                glClearBufferfv(GL_COLOR, 0, stack.floats(color.x(), color.y(), color.z(), color.w()));
                glColorMask(mask.get(0) != 0, mask.get(1) != 0, mask.get(2) != 0, mask.get(3) != 0);
            }
            if (depth.isPresent()) {
                boolean previous = glGetBoolean(GL_DEPTH_WRITEMASK);
                glDepthMask(true);
                if (stencil) {
                    int mask = glGetInteger(GL_STENCIL_WRITEMASK);
                    glStencilMask(0xff);
                    glClearBufferfi(GL_DEPTH_STENCIL, 0, (float) depth.getAsDouble(), 0);
                    glStencilMask(mask);
                } else {
                    glClearBufferfv(GL_DEPTH, 0, stack.floats((float) depth.getAsDouble()));
                }
                glDepthMask(previous);
            }
        }
    }

    public RenderPass createRenderPass(Supplier<String> name, GpuTextureView color, Optional<Vector4f> clear) {
        return createRenderPass(name, color, clear, null, OptionalDouble.empty());
    }

    public RenderPass createRenderPass(Supplier<String> name, @Nullable GpuTextureView color, Optional<Vector4f> clearColor,
                                       @Nullable GpuTextureView depth, OptionalDouble clearDepth) {
        var framebuffer = new Framebuffer(color == null ? null : color.texture(), depth == null ? null : depth.texture());
        try {
            if (clearColor.isPresent() || clearDepth.isPresent()) {
                clear(clearColor.orElse(null), clearDepth, depth != null && depth.texture().getFormat().hasStencilAspect());
            }
            return new RenderPass(framebuffer);
        } catch (RuntimeException failure) {
            framebuffer.close();
            throw failure;
        }
    }

    public RenderPass createRenderPass(RenderPassDescriptor descriptor) {
        return createRenderPass(descriptor.name(), null, Optional.empty(), descriptor.depth(), OptionalDouble.empty());
    }

    public void submit() {
        glFlush();
    }
}
