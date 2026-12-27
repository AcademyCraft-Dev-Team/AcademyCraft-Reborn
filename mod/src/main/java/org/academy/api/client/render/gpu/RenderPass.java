package org.academy.api.client.render.gpu;

import com.mojang.blaze3d.vertex.VertexFormat;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static org.lwjgl.opengl.GL33C.*;

public final class RenderPass implements AutoCloseable {
    private final Framebuffer target;
    private final PassState state = new PassState();
    private final int vao = glGenVertexArrays();
    private final Map<String, GpuBufferSlice> uniforms = new HashMap<>();
    private final Map<String, TextureBinding> textures = new HashMap<>();
    private final Map<Integer, GpuBufferSlice> vertices = new HashMap<>();
    private @Nullable CompiledRenderPipeline compiled;
    private VertexFormat.IndexType indexType = VertexFormat.IndexType.SHORT;
    private int enabledAttributes;
    private boolean closed;

    private record TextureBinding(GpuTextureView view, GpuSampler sampler) {}

    RenderPass(Framebuffer framebuffer) {
        target = framebuffer;
        glBindVertexArray(vao);
    }

    int width() {
        return target.width;
    }

    int height() {
        return target.height;
    }

    boolean needs(String block) {
        return compiled != null && compiled.blocks.containsKey(block) && !uniforms.containsKey(block);
    }

    public void setPipeline(CompiledRenderPipeline program) {
        compiled = program;
        glUseProgram(program.program());
        var pipeline = program.pipeline;
        PassState.enable(GL_CULL_FACE, pipeline.cull);
        glPolygonMode(GL_FRONT_AND_BACK, pipeline.mode.value);
        var depth = pipeline.depth;
        PassState.enable(GL_DEPTH_TEST, depth != null);
        glDepthMask(depth != null && depth.depthWrite());
        if (depth != null) glDepthFunc(depth.comparison().value);
        var stencil = depth != null ? depth.stencil() : null;
        PassState.enable(GL_STENCIL_TEST, stencil != null);
        if (stencil != null) {
            var op = stencil.operations();
            glStencilFunc(op.comparison().value, stencil.reference(), stencil.readMask());
            glStencilMask(stencil.writeMask());
            glStencilOp(op.fail().value, op.depthFail().value, op.pass().value);
        }
        var color = pipeline.color;
        var blend = color.blendFunction();
        PassState.enable(GL_BLEND, blend.isPresent());
        blend.ifPresent(function -> {
            glBlendEquation(function.equation());
            glBlendFuncSeparate(function.sourceColor().value, function.destColor().value,
                    function.sourceAlpha().value, function.destAlpha().value);
        });
        int mask = color.writeMask();
        glColorMask((mask & 1) != 0, (mask & 2) != 0, (mask & 4) != 0, (mask & 8) != 0);
    }

    public void setUniform(String name, GpuBufferSlice buffer) {
        uniforms.put(name, buffer);
    }

    public void setUniform(String name, GpuBuffer buffer) {
        setUniform(name, buffer.slice());
    }

    public void setUniform(String name, GpuTextureView view, GpuSampler sampler) {
        textures.put(name, new TextureBinding(view, sampler));
    }

    public void setVertexBuffer(int slot, @Nullable GpuBufferSlice buffer) {
        if (buffer == null) vertices.remove(slot);
        else vertices.put(slot, buffer);
    }

    public void setIndexBuffer(GpuBuffer indices, VertexFormat.IndexType type) {
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, indices.id());
        indexType = type;
    }

    public void enableScissor(int x, int y, int width, int height) {
        glEnable(GL_SCISSOR_TEST);
        glScissor(x, y, Math.max(0, width), Math.max(0, height));
    }

    public void disableScissor() {
        glDisable(GL_SCISSOR_TEST);
    }

    private int prepare(int firstInstance) {
        var shader = Objects.requireNonNull(compiled, "Missing render pipeline");
        Graphics.bindDefaultUniforms(this);
        shader.blocks.forEach((name, index) -> {
            var slice = uniforms.get(name);
            if (slice == null) throw new IllegalStateException("Missing uniform " + name + " for " + shader.pipeline.getLocation());
            state.saveUniform(index);
            glBindBufferRange(GL_UNIFORM_BUFFER, index, slice.buffer().id(), slice.offset(), slice.length());
        });
        shader.samplers.forEach((name, unit) -> {
            var binding = textures.get(name);
            if (binding == null) throw new IllegalStateException("Missing texture " + name + " for " + shader.pipeline.getLocation());
            state.activateTexture(unit);
            glBindTexture(GL_TEXTURE_2D, binding.view.texture().id());
            glBindSampler(unit, binding.sampler.id());
        });
        int location = 0;
        var formats = shader.pipeline.getVertexFormatBindings();
        for (int slot = 0; slot < formats.size(); slot++) {
            var format = formats.get(slot);
            if (format == null) continue;
            var slice = Objects.requireNonNull(vertices.get(slot), "Missing vertex binding " + slot);
            glBindBuffer(GL_ARRAY_BUFFER, slice.buffer().id());
            location = VertexLayout.configure(format, slice.offset(), location, firstInstance);
        }
        for (int i = location; i < enabledAttributes; i++) glDisableVertexAttribArray(i);
        enabledAttributes = location;
        return shader.pipeline.getPrimitiveTopology().asGLMode;
    }

    public void drawIndexed(int count, int instances, int firstIndex, int baseVertex, int firstInstance) {
        int mode = prepare(firstInstance);
        glDrawElementsInstancedBaseVertex(mode, count, indexType.asGLType, (long) firstIndex * indexType.bytes, instances, baseVertex);
    }

    public void draw(int count, int instances, int firstVertex, int firstInstance) {
        glDrawArraysInstanced(prepare(firstInstance), firstVertex, count, instances);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            state.restore();
            glDeleteVertexArrays(vao);
        } finally {
            target.close();
        }
    }
}
