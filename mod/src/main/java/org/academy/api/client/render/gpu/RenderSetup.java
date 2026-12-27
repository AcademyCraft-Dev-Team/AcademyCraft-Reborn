package org.academy.api.client.render.gpu;

import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.client.render.Render;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;

public final class RenderSetup {
    private final RenderPipeline pipeline;
    private final Map<String, Texture> textures = new LinkedHashMap<>();
    private boolean sort;

    private record Texture(Supplier<GpuTextureView> view, Supplier<GpuSampler> sampler) {}

    private RenderSetup(RenderPipeline pipeline) {
        this.pipeline = pipeline;
    }

    public static RenderSetup builder(RenderPipeline pipeline) {
        return new RenderSetup(pipeline);
    }

    public RenderSetup withTexture(String name, ResourceLocation resource) {
        return withTexture(name, resource, () -> Graphics.sampler(Minecraft.getInstance().getTextureManager().getTexture(resource)));
    }

    public RenderSetup withTexture(String name, ResourceLocation resource, Supplier<GpuSampler> sampler) {
        return withTexture(name, () -> Graphics.textureView(Minecraft.getInstance().getTextureManager().getTexture(resource)), sampler);
    }

    public RenderSetup withTexture(String name, Supplier<GpuTextureView> view, Supplier<GpuSampler> sampler) {
        textures.put(name, new Texture(view, sampler));
        return this;
    }

    public RenderSetup sortOnUpload() {
        sort = true;
        return this;
    }

    public RenderSetup createRenderSetup() {
        return this;
    }

    public static RenderType create(String name, RenderSetup setup) {
        return new PipelineType(name, setup);
    }

    private static final class PipelineType extends RenderType {
        private final RenderSetup setup;

        private PipelineType(String name, RenderSetup setup) {
            super(name, Objects.requireNonNull(setup.pipeline.getVertexFormatBinding(0)), setup.pipeline.getPrimitiveTopology(),
                    TRANSIENT_BUFFER_SIZE, false, setup.sort, () -> {}, () -> {});
            this.setup = setup;
        }

        @Override
        public void draw(MeshData data) {
            var device = Graphics.getDevice();
            var target = Render.getOutputTarget(this);
            var state = data.drawState();
            try (data;
                 var vertices = device.createBuffer(() -> name, GpuBuffer.USAGE_VERTEX, data.vertexBuffer());
                 var indices = data.indexBuffer() == null ? null :
                         device.createBuffer(() -> name, GpuBuffer.USAGE_INDEX, data.indexBuffer());
                 var pass = device.createCommandEncoder().createRenderPass(() -> name, Graphics.colorView(target),
                         Optional.empty(), Graphics.depthView(target), OptionalDouble.empty())) {
                pass.setPipeline(Graphics.getCompiledPipeline(setup.pipeline));
                setup.textures.forEach((key, texture) -> pass.setUniform(key, texture.view.get(), texture.sampler.get()));
                pass.setVertexBuffer(0, vertices.slice());
                if (indices != null) {
                    pass.setIndexBuffer(indices, state.indexType());
                } else {
                    var sequential = Graphics.getSequentialBuffer(state.mode());
                    pass.setIndexBuffer(sequential.getBuffer(state.indexCount()), sequential.type());
                }
                pass.drawIndexed(state.indexCount(), 1, 0, 0, 0);
            }
        }
    }
}
