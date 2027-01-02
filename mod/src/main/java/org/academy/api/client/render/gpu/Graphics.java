package org.academy.api.client.render.gpu;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.api.client.render.Render;
import org.academy.api.common.util.ScopedBinding;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;

import static org.lwjgl.opengl.GL32C.*;

@EventBusSubscriber(Dist.CLIENT)
public final class Graphics {
    static final ScopedBinding<GpuDevice> ACTIVE_DEVICE = ScopedBinding.newInstance();
    private static final GpuDevice DEVICE = new GpuDevice();
    private static final SamplerCache SAMPLERS = new SamplerCache();
    private static final Map<VertexFormat.Mode, SequentialBuffer> INDICES = new EnumMap<>(VertexFormat.Mode.class);
    private static @Nullable DynamicUniforms uniforms;
    private static @Nullable ProjectionMatrixBuffer projection;
    private static @Nullable DynamicGpuDataStorageMapped<DynamicGpuData> globals;

    private Graphics() {}

    public static GpuDevice getDevice() {
        return ACTIVE_DEVICE.orElse(DEVICE);
    }

    public static SamplerCache getSamplerCache() {
        return SAMPLERS;
    }

    public static CompiledRenderPipeline getCompiledPipeline(RenderPipeline pipeline) {
        return getDevice().compiled(pipeline);
    }

    public static SequentialBuffer getSequentialBuffer(VertexFormat.Mode mode) {
        return INDICES.computeIfAbsent(mode, SequentialBuffer::new);
    }

    public static DynamicUniforms getDynamicUniforms() {
        if (uniforms == null) uniforms = new DynamicUniforms();
        return uniforms;
    }

    public static GpuBufferSlice getProjectionMatrixBuffer() {
        if (projection == null) projection = new ProjectionMatrixBuffer("Game projection");
        return projection.getBuffer(RenderSystem.getProjectionMatrix());
    }

    public static void bindDefaultUniforms(RenderPass pass) {
        if (pass.needs("Projection")) pass.setUniform("Projection", getProjectionMatrixBuffer());
        if (pass.needs("DynamicTransforms")) {
            var color = RenderSystem.getShaderColor();
            pass.setUniform("DynamicTransforms", getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrix(),
                    new Vector4f(color[0], color[1], color[2], color[3]), new Vector3f(), RenderSystem.getTextureMatrix()));
        }
        if (pass.needs("Globals") || pass.needs("Fog")) {
            if (globals == null) globals = new DynamicGpuDataStorageMapped<>("Globals", 64, GpuBuffer.USAGE_UNIFORM, 128);
            if (pass.needs("Globals")) {
                var slice = globals.writeData(bytes -> Std140Builder.intoBuffer(bytes)
                        .putVec2(pass.width(), pass.height()).putFloat(RenderSystem.getShaderGameTime())
                        .putFloat(RenderSystem.getShaderLineWidth()));
                pass.setUniform("Globals", slice);
            }
            if (pass.needs("Fog")) {
                var color = RenderSystem.getShaderFogColor();
                var slice = globals.writeData(bytes -> Std140Builder.intoBuffer(bytes)
                        .putVec4(color[0], color[1], color[2], color[3])
                        .putVec2(RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd())
                        .putVec2(RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd()));
                pass.setUniform("Fog", slice);
            }
        }
    }

    public static TextureTarget target(@Nullable String name, int width, int height, boolean depth) {
        return target(name, width, height, GpuFormat.RGBA8_UNORM, depth ? GpuFormat.D32_FLOAT : null);
    }

    public static TextureTarget target(@Nullable String name, int width, int height, GpuFormat color, @Nullable GpuFormat depth) {
        return new GpuRenderTarget(width, height, color, depth);
    }

    public static GpuTexture colorTexture(RenderTarget target) {
        var format = target instanceof GpuRenderTarget gpu ? gpu.color : GpuFormat.RGBA8_UNORM;
        return new GpuTexture(target.getColorTextureId(), target.width, target.height, format, false);
    }

    public static @Nullable GpuTexture depthTexture(RenderTarget target) {
        if (!target.useDepth) return null;
        var format = target.isStencilEnabled() ? GpuFormat.D32_FLOAT_S8_UINT : GpuFormat.D32_FLOAT;
        return new GpuTexture(target.getDepthTextureId(), target.width, target.height, format, false);
    }

    public static GpuTextureView colorView(RenderTarget target) {
        return new GpuTextureView(colorTexture(target));
    }

    public static @Nullable GpuTextureView depthView(RenderTarget target) {
        var depth = depthTexture(target);
        return depth == null ? null : new GpuTextureView(depth);
    }

    public static GpuTextureView lightmap() {
        int previous = RenderSystem.getShaderTexture(2);
        Minecraft.getInstance().gameRenderer.lightTexture().turnOnLightLayer();
        int id = RenderSystem.getShaderTexture(2);
        RenderSystem.setShaderTexture(2, previous);
        return new GpuTextureView(new GpuTexture(id, 16, 16, GpuFormat.RGBA8_UNORM, false));
    }

    public static GpuTextureView textureView(AbstractTexture texture) {
        return new GpuTextureView(texture(texture));
    }

    public static GpuTexture texture(AbstractTexture texture) {
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        int id = texture.getId();
        glBindTexture(GL_TEXTURE_2D, id);
        int width = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH);
        int height = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT);
        glBindTexture(GL_TEXTURE_2D, previous);
        return new GpuTexture(id, width, height, GpuFormat.RGBA8_UNORM, false);
    }

    public static GpuSampler sampler(AbstractTexture texture) {
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        glBindTexture(GL_TEXTURE_2D, texture.getId());
        int min = glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER);
        int mag = glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER);
        int wrap = glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S);
        glBindTexture(GL_TEXTURE_2D, previous);
        var mode = mag == GL_LINEAR ? FilterMode.LINEAR : FilterMode.NEAREST;
        boolean mipmap = min != GL_NEAREST && min != GL_LINEAR;
        return wrap == GL_REPEAT ? SAMPLERS.getRepeat(mode, mipmap) : SAMPLERS.getClampToEdge(mode, mipmap);
    }

    @SubscribeEvent
    public static void afterFrame(RenderFrameEvent.Post ignored) {
        DEVICE.createCommandEncoder().transientMemory().endFrame();
        if (uniforms != null) uniforms.endFrame();
        if (globals != null) globals.endFrame();
        Render.Buffers.getResourcePool().endFrame();
    }

    public static void close() {
        DEVICE.createCommandEncoder().transientMemory().endFrame();
        if (projection != null) projection.close();
        if (uniforms != null) uniforms.close();
        if (globals != null) globals.close();
        globals = null;
        uniforms = null;
        projection = null;
        INDICES.values().forEach(SequentialBuffer::close);
        INDICES.clear();
        SAMPLERS.close();
        DEVICE.close();
    }
}
