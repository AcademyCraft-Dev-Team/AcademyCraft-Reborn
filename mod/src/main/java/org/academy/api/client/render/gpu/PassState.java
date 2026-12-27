package org.academy.api.client.render.gpu;

import org.lwjgl.system.MemoryStack;

import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.opengl.GL33C.*;

final class PassState {
    private final int program = glGetInteger(GL_CURRENT_PROGRAM);
    private final int vertexArray = glGetInteger(GL_VERTEX_ARRAY_BINDING);
    private final int arrayBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
    private final int uniformBuffer = glGetInteger(GL_UNIFORM_BUFFER_BINDING);
    private final int activeTexture = glGetInteger(GL_ACTIVE_TEXTURE);
    private final int[] scissorBox = new int[4];
    private final int[] polygon = new int[2];
    private final boolean cull = glIsEnabled(GL_CULL_FACE);
    private final boolean depth = glIsEnabled(GL_DEPTH_TEST);
    private final boolean stencil = glIsEnabled(GL_STENCIL_TEST);
    private final boolean blend = glIsEnabled(GL_BLEND);
    private final int depthFunc = glGetInteger(GL_DEPTH_FUNC);
    private final boolean depthWrite = glGetBoolean(GL_DEPTH_WRITEMASK);
    private final int stencilFunc = glGetInteger(GL_STENCIL_FUNC);
    private final int stencilRef = glGetInteger(GL_STENCIL_REF);
    private final int stencilRead = glGetInteger(GL_STENCIL_VALUE_MASK);
    private final int stencilWrite = glGetInteger(GL_STENCIL_WRITEMASK);
    private final int stencilFail = glGetInteger(GL_STENCIL_FAIL);
    private final int stencilDepthFail = glGetInteger(GL_STENCIL_PASS_DEPTH_FAIL);
    private final int stencilPass = glGetInteger(GL_STENCIL_PASS_DEPTH_PASS);
    private final int srcColor = glGetInteger(GL_BLEND_SRC_RGB);
    private final int srcAlpha = glGetInteger(GL_BLEND_SRC_ALPHA);
    private final int destColor = glGetInteger(GL_BLEND_DST_RGB);
    private final int destAlpha = glGetInteger(GL_BLEND_DST_ALPHA);
    private final int blendColor = glGetInteger(GL_BLEND_EQUATION_RGB);
    private final int blendAlpha = glGetInteger(GL_BLEND_EQUATION_ALPHA);
    private final boolean[] mask = new boolean[4];
    private final Map<Integer, TextureBinding> textures = new HashMap<>();
    private final Map<Integer, UniformBinding> uniforms = new HashMap<>();

    private record TextureBinding(int texture, int sampler) {}
    private record UniformBinding(int buffer, long offset, long length) {}

    PassState() {
        glGetIntegerv(GL_SCISSOR_BOX, scissorBox);
        glGetIntegerv(GL_POLYGON_MODE, polygon);
        try (var stack = MemoryStack.stackPush()) {
            var values = stack.malloc(4);
            glGetBooleanv(GL_COLOR_WRITEMASK, values);
            for (int i = 0; i < 4; i++) mask[i] = values.get(i) != 0;
        }
    }

    void activateTexture(int unit) {
        glActiveTexture(GL_TEXTURE0 + unit);
        textures.computeIfAbsent(unit, slot -> new TextureBinding(glGetInteger(GL_TEXTURE_BINDING_2D), glGetInteger(GL_SAMPLER_BINDING)));
    }

    void saveUniform(int index) {
        uniforms.computeIfAbsent(index, slot -> new UniformBinding(glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, slot),
                glGetInteger64i(GL_UNIFORM_BUFFER_START, slot), glGetInteger64i(GL_UNIFORM_BUFFER_SIZE, slot)));
    }

    static void enable(int capability, boolean active) {
        if (active) glEnable(capability);
        else glDisable(capability);
    }

    void restore() {
        glUseProgram(program);
        glBindVertexArray(vertexArray);
        glBindBuffer(GL_ARRAY_BUFFER, arrayBuffer);
        uniforms.forEach((index, binding) -> {
            if (binding.buffer == 0 || binding.length == 0) glBindBufferBase(GL_UNIFORM_BUFFER, index, binding.buffer);
            else glBindBufferRange(GL_UNIFORM_BUFFER, index, binding.buffer, binding.offset, binding.length);
        });
        glBindBuffer(GL_UNIFORM_BUFFER, uniformBuffer);
        textures.forEach((unit, binding) -> {
            glActiveTexture(GL_TEXTURE0 + unit);
            glBindTexture(GL_TEXTURE_2D, binding.texture);
            glBindSampler(unit, binding.sampler);
        });
        glActiveTexture(activeTexture);
        glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
        glPolygonMode(GL_FRONT_AND_BACK, polygon[0]);
        enable(GL_CULL_FACE, cull);
        enable(GL_DEPTH_TEST, depth);
        glDepthFunc(depthFunc);
        glDepthMask(depthWrite);
        enable(GL_STENCIL_TEST, stencil);
        glStencilFunc(stencilFunc, stencilRef, stencilRead);
        glStencilMask(stencilWrite);
        glStencilOp(stencilFail, stencilDepthFail, stencilPass);
        enable(GL_BLEND, blend);
        glBlendFuncSeparate(srcColor, destColor, srcAlpha, destAlpha);
        glBlendEquationSeparate(blendColor, blendAlpha);
        glColorMask(mask[0], mask[1], mask[2], mask[3]);
    }
}
