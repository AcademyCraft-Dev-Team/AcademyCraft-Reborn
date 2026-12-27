package org.academy.api.client.gui;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.academy.api.client.render.gpu.Graphics;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

import static org.lwjgl.opengl.GL32C.*;

public final class GuiRenderTarget implements AutoCloseable {
    private final String name;
    private @Nullable RenderTarget target;

    public GuiRenderTarget(String name) {
        this.name = name;
    }

    public boolean hasSize(int size) {
        return target != null && target.width == size;
    }

    public void render(int size, float extent, Consumer<RenderTarget> draw) {
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        buffers.endBatch();
        var previousFramebuffer = glGetInteger(GL_FRAMEBUFFER_BINDING);
        var viewport = new int[4];
        glGetIntegerv(GL_VIEWPORT, viewport);
        var scissor = new int[4];
        var clipped = glIsEnabled(GL_SCISSOR_TEST);
        if (clipped) {
            glGetIntegerv(GL_SCISSOR_BOX, scissor);
            RenderSystem.disableScissor();
        }
        var previousProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        try {
            if (!hasSize(size)) {
                close();
                target = Graphics.target(name, size, size, true);
                target.setClearColor(0, 0, 0, 0);
            }
            target.clear(Minecraft.ON_OSX);
            target.bindWrite(true);
            var projection = new Matrix4f().setOrtho(0, extent, extent, 0, -1024, 1024);
            RenderSystem.setProjectionMatrix(projection, VertexSorting.ORTHOGRAPHIC_Z);
            modelView.identity();
            RenderSystem.applyModelViewMatrix();
            Lighting.setupFor3DItems();
            draw.accept(target);
            buffers.endBatch();
        } finally {
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(previousProjection, sorting);
            GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, previousFramebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            if (clipped) RenderSystem.enableScissor(scissor[0], scissor[1], scissor[2], scissor[3]);
        }
    }

    public void blit(GuiGraphics graphics, int x, int y, int size) {
        if (target != null) blit(graphics, target, x, y, size, size);
    }

    public static void blit(GuiGraphics graphics, RenderTarget texture, int x, int y, int width, int height) {
        graphics.flush();
        var pose = graphics.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.disableDepthTest();
        try {
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderTexture(0, texture.getColorTextureId());
            var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            buffer.addVertex(pose, x, y, 0).setUv(0, 1);
            buffer.addVertex(pose, x, y + height, 0).setUv(0, 0);
            buffer.addVertex(pose, x + width, y + height, 0).setUv(1, 0);
            buffer.addVertex(pose, x + width, y, 0).setUv(1, 1);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        } finally {
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
        }
    }

    @Override
    public void close() {
        if (target == null) return;
        target.destroyBuffers();
        target = null;
    }
}
