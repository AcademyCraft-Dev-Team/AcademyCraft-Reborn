package org.academy.api.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.academy.AcademyCraft;
import org.academy.api.client.gui.environment.UiEnvironment;
import org.academy.api.client.gui.frame.UiSampleWindow;
import org.academy.api.client.render.gpu.*;
import org.academy.api.client.render.gpu.BindGroupLayouts;
import org.academy.api.client.render.gpu.CrossFrameResourcePool;
import org.academy.api.client.render.gpu.FilterMode;
import org.academy.api.client.render.gpu.GpuBuffer;
import org.academy.api.client.render.gpu.GpuFormat;
import org.academy.api.client.render.gpu.GpuSampler;
import org.academy.api.client.render.gpu.GpuTextureView;
import org.academy.api.client.render.gpu.Graphics;
import org.academy.api.client.render.gpu.RenderSetup;
import org.academy.api.client.render.gpu.Std140Builder;
import org.academy.api.client.render.gpu.Std140SizeCalculator;
import org.academy.api.client.render.gpu.StencilOperation;
import org.academy.api.client.render.gpu.StencilPerFaceTest;
import org.academy.api.client.render.gpu.StencilTest;
import org.academy.api.client.render.gpu.UiLightmap;
import org.academy.api.client.render.post.DirectionalFieldRenderer;
import org.academy.api.client.render.post.GlowEffect;
import org.academy.api.client.render.post.PostEffect;
import org.academy.api.client.resources.R;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector2f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import static net.minecraft.client.renderer.RenderType.entitySolid;
import static net.minecraft.client.renderer.RenderType.entityTranslucent;
import static org.academy.AcademyCraft.academy;
import static org.academy.api.client.render.Render.GaussianSamples.MAX_GAUSSIAN_SAMPLES;
import static org.academy.api.client.render.Render.GaussianSamples.getGaussianSamples;
import static org.academy.api.client.render.gpu.RenderPipeline.builder;
import static org.academy.api.client.render.gpu.RenderSetup.create;

public final class Render {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final IdentityHashMap<RenderType, Supplier<RenderTarget>> OUTPUT_TARGETS = new IdentityHashMap<>();

    private Render() {
    }

    public static void init() {
        Buffers.init();
        TextureViews.init();
    }

    public static void resize() {
        GlowEffect.onResize();
        Buffers.getResourcePool().clear();
        if (Buffers.instance != null) {
            Buffers.getInstance().recreateSDC();
        }
    }

    public static void runBlitPass(
            GpuTextureView color, RenderPipeline pipeline, GpuBuffer fullscreenQuadVertexBuffer,
            List<TextureBinding> textures, List<UniformBinding> uniforms,
            boolean clear
    ) {
        runBlitPass(color, null, clear, false, pipeline, fullscreenQuadVertexBuffer, textures, uniforms);
    }

    public static RenderType registerOutputTarget(RenderType type, Supplier<RenderTarget> target) {
        OUTPUT_TARGETS.put(type, target);
        return type;
    }

    public static RenderTarget getOutputTarget(RenderType type) {
        var target = OUTPUT_TARGETS.get(type);
        return target != null ? target.get() : Minecraft.getInstance().getMainRenderTarget();
    }

    public static void runBlitPass(
            GpuTextureView color, @Nullable GpuTextureView depth,
            boolean clearColor, boolean clearDepth,
            RenderPipeline pipeline, GpuBuffer fullscreenQuadVertexBuffer,
            List<TextureBinding> textures, List<UniformBinding> uniforms
    ) {
        var commandEncoder = Graphics.getDevice().createCommandEncoder();

        try (
                var renderPass = depth == null
                        ? commandEncoder.createRenderPass
                        (
                                () -> "Blit Pass to " + color,
                                color,
                                clearColor ? Optional.of(new Vector4f(0)) : Optional.empty()
                        )
                        : commandEncoder.createRenderPass
                        (
                                () -> "Blit Pass to " + color + depth,
                                color,
                                clearColor ? Optional.of(new Vector4f(0)) : Optional.empty(),
                                depth,
                                clearDepth ? OptionalDouble.of(1) : OptionalDouble.empty()
                        )
        ) {
            renderPass.setPipeline(Graphics.getCompiledPipeline(pipeline));

            for (var texture : textures) {
                renderPass.setUniform(texture.name(), texture.view(), texture.sampler());
            }
            for (var uniform : uniforms) {
                renderPass.setUniform(uniform.name(), uniform.slice());
            }

            renderPass.setVertexBuffer(0, fullscreenQuadVertexBuffer.slice());
            var sequentialBuffer = Graphics.getSequentialBuffer(VertexFormat.Mode.QUADS);
            renderPass.setIndexBuffer(sequentialBuffer.getBuffer(6), sequentialBuffer.type());
            renderPass.drawIndexed(6, 1, 0, 0, 0);
        }
        UiSampleWindow.recordBlit(pipeline);
    }

    public static void close() {
        DirectionalFieldRenderer.close();
        Buffers.getResourcePool().close();
        Buffers.close();
        TextureViews.close();
        Graphics.close();
    }

    public static final class SamplerCaches {
        public static final GpuSampler LINEAR_CLAMP_TO_EDGE = Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
    }

    public record GaussianSamples(int sampleCount, Vector4f[] samples) {
        public static final int MAX_GAUSSIAN_SAMPLES = 24;
        private static final float SIGMA_SCALE = 0.5f;
        private static final float MAX_SIGMA = 3.0f;
        private static final float[] BASE_OFFSET;
        private static final float[] BASE_WEIGHT;

        static {
            BASE_OFFSET = new float[MAX_GAUSSIAN_SAMPLES];
            BASE_WEIGHT = new float[MAX_GAUSSIAN_SAMPLES];
            var total = 0.0f;
            var step = MAX_SIGMA / (MAX_GAUSSIAN_SAMPLES - 1);
            for (var i = 0; i < MAX_GAUSSIAN_SAMPLES; i++) {
                BASE_OFFSET[i] = i * step;
                BASE_WEIGHT[i] = (float) Math.exp(-0.5 * BASE_OFFSET[i] * BASE_OFFSET[i]);
                total += (i == 0 ? 1.0f : 2.0f) * BASE_WEIGHT[i];
            }
            for (var i = 0; i < MAX_GAUSSIAN_SAMPLES; i++) {
                BASE_WEIGHT[i] /= total;
            }
        }

        public static GaussianSamples getGaussianSamples(float radius) {
            var sigma = radius * SIGMA_SCALE;
            var samples = new Vector4f[MAX_GAUSSIAN_SAMPLES];
            for (var i = 0; i < MAX_GAUSSIAN_SAMPLES; i++) {
                var offset = BASE_OFFSET[i] * sigma;
                samples[i] = new Vector4f(offset, offset, BASE_WEIGHT[i], 0.0f);
            }
            return new GaussianSamples(MAX_GAUSSIAN_SAMPLES, samples);
        }
    }

    public record BlurUniforms(Vector2f outSize, Vector2f blurDir, int sampleCount, Vector4f[] samples) {
        public static final int UBO_SIZE;

        static {
            var calculator = new Std140SizeCalculator().putVec2().putVec2().putInt();
            for (var i = 0; i < MAX_GAUSSIAN_SAMPLES; i++) {
                calculator.putVec4();
            }
            UBO_SIZE = calculator.get();
        }

        public static void writeBlurUniforms(Vector2f outSize, float dirX, float dirY, float radius) {
            try (var memoryStack = MemoryStack.stackPush()) {
                var samples = getGaussianSamples(radius);
                var builder = Std140Builder.onStack(memoryStack, UBO_SIZE);
                new Render.BlurUniforms(outSize, new Vector2f(dirX, dirY), samples.sampleCount(), samples.samples()).write(builder);
                var byteBuffer = builder.get();
                Graphics.getDevice().createCommandEncoder().writeToBuffer(getBlurUniformsBuffer().slice(), byteBuffer);
            }
        }

        public static GpuBuffer getBlurUniformsBuffer() {
            return Buffers.getInstance().getBlurUniformsBuffer();
        }

        public void write(Std140Builder builder) {
            builder.putVec2(outSize).putVec2(blurDir).putInt(sampleCount);
            for (var sample : samples) {
                builder.putVec4(sample);
            }
        }
    }

    public static final class Buffers {
        public static final int PROJECTION_UBO_SIZE = new Std140SizeCalculator().putMat4f().get();
        private static final CrossFrameResourcePool RESOURCE_POOL = new CrossFrameResourcePool(3);
        private static final ByteBufferBuilder BYTE_BUFFER_BUILDER = new ByteBufferBuilder(786432);
        @Nullable
        private static Buffers instance;

        private final GpuBuffer projectionUB;
        private final GpuBuffer fullScreenQuadVBNDC;
        private final GpuBuffer fullScreenQuadUvVBNDC;
        private final GpuBuffer fullScreenQuadUvColorVBNDC;
        private final GpuBuffer blurUniformsBuffer;
        private GpuBuffer fullScreenQuadUvVBSDC;
        private GpuBuffer fullScreenQuadUvColorVBSDC;
        @Nullable
        private Matrix4fc lastProjection;

        private Buffers() {
            fullScreenQuadVBNDC = createNDC();
            fullScreenQuadUvVBNDC = createUvNDC();
            fullScreenQuadUvColorVBNDC = createUvColorNDC();
            createSDC();
            projectionUB = createProjection();

            var device = Graphics.getDevice();
            var uboUsage = GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST;
            blurUniformsBuffer = device.createBuffer(() -> "Blur UBO", uboUsage, Render.BlurUniforms.UBO_SIZE);
        }

        public static void init() {
            if (instance == null) instance = new Buffers();
        }

        public static void close() {
            if (instance != null) {
                instance.closeInternal();
                instance = null;
            }
        }

        public static Buffers getInstance() {
            if (instance == null) {
                throw new IllegalStateException(
                        "Render.Buffers has not been initialized."
                );
            }
            return instance;
        }

        public static ByteBufferBuilder getByteBufferBuilder() {
            return BYTE_BUFFER_BUILDER;
        }

        public static CrossFrameResourcePool getResourcePool() {
            return RESOURCE_POOL;
        }

        private void closeInternal() {
            fullScreenQuadVBNDC.close();
            fullScreenQuadUvVBNDC.close();
            fullScreenQuadUvColorVBNDC.close();
            fullScreenQuadUvVBSDC.close();
            fullScreenQuadUvColorVBSDC.close();
            projectionUB.close();
            blurUniformsBuffer.close();
        }

        public void recreateSDC() {
            fullScreenQuadUvVBSDC.close();
            fullScreenQuadUvColorVBSDC.close();
            createSDC();
        }

        private void createSDC() {
            var environment = UiEnvironment.get();
            var width = environment.getGuiScaledWidth();
            var height = environment.getGuiScaledHeight();

            try (
                    var byteBufferBuilder = new ByteBufferBuilder(
                            DefaultVertexFormat.POSITION_TEX.getVertexSize() * 4
                    )
            ) {
                var bufferBuilder = new BufferBuilder(
                        byteBufferBuilder, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX
                );
                bufferBuilder.addVertex(0, 0, 0.0F).setUv(0.0F, 0.0F);
                bufferBuilder.addVertex(width, 0, 0.0F).setUv(1.0F, 0.0F);
                bufferBuilder.addVertex(width, height, 0.0F).setUv(1.0F, 1.0F);
                bufferBuilder.addVertex(0, height, 0.0F).setUv(0.0F, 1.0F);

                try (var meshData = bufferBuilder.buildOrThrow()) {
                    fullScreenQuadUvVBSDC = Graphics.getDevice().createBuffer(
                            () -> "Fullscreen Quad SDC", GpuBuffer.USAGE_VERTEX, meshData.vertexBuffer()
                    );
                }
            }

            try (
                    var byteBufferBuilder = new ByteBufferBuilder(
                            DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize() * 4
                    )
            ) {
                var bufferBuilder = new BufferBuilder(
                        byteBufferBuilder, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR
                );
                var white = -1;
                bufferBuilder.addVertex(0, height, 0.0F).setUv(0.0F, 1.0F).setColor(white);
                bufferBuilder.addVertex(0, 0, 0.0F).setUv(0.0F, 0.0F).setColor(white);
                bufferBuilder.addVertex(width, 0, 0.0F).setUv(1.0F, 0.0F).setColor(white);
                bufferBuilder.addVertex(width, height, 0.0F).setUv(1.0F, 1.0F).setColor(white);

                try (var meshData = bufferBuilder.buildOrThrow()) {
                    fullScreenQuadUvColorVBSDC = Graphics.getDevice().createBuffer(
                            () -> "Fullscreen Quad Color SDC", GpuBuffer.USAGE_VERTEX, meshData.vertexBuffer()
                    );
                }
            }
        }

        private GpuBuffer createNDC() {
            try (
                    var byteBufferBuilder = new ByteBufferBuilder(
                            DefaultVertexFormat.POSITION.getVertexSize() * 4
                    )
            ) {
                var bufferBuilder = new BufferBuilder(
                        byteBufferBuilder, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION
                );
                bufferBuilder.addVertex(-1.0F, -1.0F, 0.0F);
                bufferBuilder.addVertex(1.0F, -1.0F, 0.0F);
                bufferBuilder.addVertex(1.0F, 1.0F, 0.0F);
                bufferBuilder.addVertex(-1.0F, 1.0F, 0.0F);

                try (var meshData = bufferBuilder.buildOrThrow()) {
                    return Graphics.getDevice().createBuffer(
                            () -> "Fullscreen Quad NDC", GpuBuffer.USAGE_VERTEX, meshData.vertexBuffer()
                    );
                }
            }
        }

        private GpuBuffer createUvNDC() {
            try (
                    var byteBufferBuilder = new ByteBufferBuilder(
                            DefaultVertexFormat.POSITION_TEX.getVertexSize() * 4
                    )
            ) {
                var bufferBuilder = new BufferBuilder(
                        byteBufferBuilder, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX
                );
                bufferBuilder.addVertex(-1.0F, -1.0F, 0.0F).setUv(0.0F, 0.0F);
                bufferBuilder.addVertex(1.0F, -1.0F, 0.0F).setUv(1.0F, 0.0F);
                bufferBuilder.addVertex(1.0F, 1.0F, 0.0F).setUv(1.0F, 1.0F);
                bufferBuilder.addVertex(-1.0F, 1.0F, 0.0F).setUv(0.0F, 1.0F);

                try (var meshData = bufferBuilder.buildOrThrow()) {
                    return Graphics.getDevice().createBuffer(
                            () -> "Fullscreen Quad NDC", GpuBuffer.USAGE_VERTEX, meshData.vertexBuffer()
                    );
                }
            }
        }

        private GpuBuffer createUvColorNDC() {
            try (
                    var byteBufferBuilder = new ByteBufferBuilder(
                            DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize() * 4
                    )
            ) {
                var bufferBuilder = new BufferBuilder(
                        byteBufferBuilder, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR
                );
                var white = -1;
                bufferBuilder.addVertex(-1.0F, -1.0F, 0.0F).setUv(0.0F, 0.0F).setColor(white);
                bufferBuilder.addVertex(1.0F, -1.0F, 0.0F).setUv(1.0F, 0.0F).setColor(white);
                bufferBuilder.addVertex(1.0F, 1.0F, 0.0F).setUv(1.0F, 1.0F).setColor(white);
                bufferBuilder.addVertex(-1.0F, 1.0F, 0.0F).setUv(0.0F, 1.0F).setColor(white);

                try (var meshData = bufferBuilder.buildOrThrow()) {
                    return Graphics.getDevice().createBuffer(
                            () -> "Fullscreen Quad NDC", GpuBuffer.USAGE_VERTEX, meshData.vertexBuffer()
                    );
                }
            }
        }

        private GpuBuffer createProjection() {
            var device = Graphics.getDevice();
            var uboUsage = GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST;
            return device.createBuffer(
                    () -> "Projection UBO", uboUsage, PROJECTION_UBO_SIZE
            );
        }

        public GpuBuffer getProjectionUB(Matrix4fc projection) {
            if (lastProjection != null && projection.equals(lastProjection, 0)) return projectionUB;
            try (var memoryStack = MemoryStack.stackPush()) {
                var builder = Std140Builder.onStack(memoryStack, PROJECTION_UBO_SIZE);
                builder.putMat4f(projection);
                var byteBuffer = builder.get();
                Graphics.getDevice().createCommandEncoder().writeToBuffer(projectionUB.slice(), byteBuffer);
            }
            lastProjection = new Matrix4f(projection);
            return projectionUB;
        }

        public GpuBuffer getFSQuadUvVBNDC() {
            return fullScreenQuadUvVBNDC;
        }

        public GpuBuffer getFSQuadVBNDC() {
            return fullScreenQuadVBNDC;
        }

        public GpuBuffer getFSQuadUvVBSDC() {
            return fullScreenQuadUvVBSDC;
        }

        public GpuBuffer getFSQuadUvColorVBSDC() {
            return fullScreenQuadUvColorVBSDC;
        }

        public GpuBuffer getFSQuadColorVBNDC() {
            return fullScreenQuadUvColorVBNDC;
        }

        public GpuBuffer getBlurUniformsBuffer() {
            return blurUniformsBuffer;
        }
    }

    public static final class TextureViews {
        @Nullable
        private static TextureViews instance;
        private final UiLightmap uiLightmap = new UiLightmap();

        private TextureViews() {
        }

        public static void init() {
            if (instance == null) instance = new TextureViews();
        }

        public static void close() {
            if (instance != null) {
                instance.closeInternal();
                instance = null;
            }
        }

        public static TextureViews getInstance() {
            if (instance == null) {
                throw new IllegalStateException(
                        "Render.Buffers has not been initialized."
                );
            }
            return instance;
        }

        public GpuTextureView getUiLightmapTextureView() {
            return uiLightmap.getTextureView();
        }

        private void closeInternal() {
            uiLightmap.close();
        }
    }

    public static final class RenderPipelines {
        private static final RenderPipeline.Snippet MATRICES_FOG_LIGHT_DIR_SNIPPET = builder()
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                .buildSnippet();
        private static final RenderPipeline.Snippet LINES_SNIPPET = builder(MATRICES_FOG_LIGHT_DIR_SNIPPET)
                .withVertexShader(R.shaders.position_color)
                .withFragmentShader(R.shaders.position_color)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR_NORMAL)
                .withPrimitiveTopology(VertexFormat.Mode.DEBUG_LINES)
                .withCull(false)
                .buildSnippet();

        public static final RenderPipeline.Snippet PROJECTION_SNIPPET = builder()
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .buildSnippet();

        public static final RenderPipeline IMGUI = builder()
                .withLocation(R.shaders.core.imgui)
                .withVertexShader(R.shaders.core.imgui)
                .withFragmentShader(R.shaders.core.imgui)
                .withVertexBinding(0, VertexLayout.builder(0)
                        .addAttribute("Position", GpuFormat.RG32_FLOAT)
                        .addAttribute("UV", GpuFormat.RG32_FLOAT)
                        .addAttribute("Color", GpuFormat.RGBA8_UNORM)
                        .build()
                )
                .withPrimitiveTopology(VertexFormat.Mode.TRIANGLES)
                .withColorTargetState(
                        new ColorTargetState(
                                new BlendFunction(
                                        BlendFactor.SRC_ALPHA, BlendFactor.ONE_MINUS_SRC_ALPHA,
                                        BlendFactor.ONE, BlendFactor.ONE_MINUS_SRC_ALPHA
                                )
                        )
                )
                .withCull(false)
                .withPolygonMode(PolygonMode.FILL)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("Projection", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("Texture", UniformType.COMBINED_IMAGE_SAMPLER)
                                .build()
                )
                .build();
        public static final RenderPipeline.Snippet BLIT_SCREEN_SNIPPET = builder()
                .withVertexShader(R.shaders.core.screen_blit)
                .withFragmentShader(R.shaders.core.screen_blit)
                .withCull(false)
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION)
                .buildSnippet();
        public static final RenderPipeline BLIT_SCREEN_WITH_BLEND = builder(BLIT_SCREEN_SNIPPET)
                .withLocation(academy("pipeline/blit_screen_with_blend"))
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .build();
        public static final RenderPipeline BLIT_SCREEN_PREMULTIPLIED_ALPHA = builder(BLIT_SCREEN_SNIPPET)
                .withLocation(academy("pipeline/blit_screen_premultiplied_alpha"))
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
                .build();
        public static final RenderPipeline BLIT_SCREEN_WITHOUT_BLEND = builder(BLIT_SCREEN_SNIPPET)
                .withLocation(academy("pipeline/blit_screen_without_blend"))
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .build();
        public static final RenderPipeline BLIT_SCREEN_WITHOUT_BLEND_INVERSE_CUTOUT = builder(BLIT_SCREEN_SNIPPET)
                .withLocation(academy("pipeline/blit_screen_without_blend_inverse_cutout"))
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(
                        new DepthStencilState(
                                CompareOp.ALWAYS_PASS,
                                false,
                                0.0F,
                                0.0F,
                                new StencilTest(
                                        new StencilPerFaceTest(
                                                StencilOperation.KEEP,
                                                StencilOperation.KEEP,
                                                StencilOperation.KEEP,
                                                CompareOp.EQUAL
                                        ),
                                        0XFF,
                                        0XFF,
                                        0
                                )
                        )
                )
                .build();
        public static final RenderPipeline GAUSSIAN_BLUR = builder(BLIT_SCREEN_SNIPPET)
                .withLocation(academy("pipeline/gaussian_blur"))
                .withFragmentShader(R.shaders.core.gaussian_blur)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("BlurInfo", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
                .build();
        public static final RenderPipeline CUTOUT_GAUSSIAN_BLUR = builder(BLIT_SCREEN_SNIPPET)
                .withLocation(academy("pipeline/cutout_gaussian_blur"))
                .withFragmentShader(R.shaders.core.gaussian_blur)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("BlurInfo", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
                .withDepthStencilState(
                        new DepthStencilState(
                                CompareOp.ALWAYS_PASS,
                                false,
                                0.0F,
                                0.0F,
                                new StencilTest(
                                        new StencilPerFaceTest(
                                                StencilOperation.KEEP,
                                                StencilOperation.KEEP,
                                                StencilOperation.KEEP,
                                                CompareOp.EQUAL
                                        ),
                                        0XFF,
                                        0XFF,
                                        1
                                )
                        )
                )
                .build();
        public static final RenderPipeline UI_GAUSSIAN_BLUR = builder(BLIT_SCREEN_SNIPPET)
                .withLocation(academy("pipeline/ui_gaussian_blur"))
                .withFragmentShader(R.shaders.core.ui_gaussian_blur)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("BlurInfo", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .withColorTargetState(ColorTargetState.DEFAULT)
                .build();
        public static final RenderPipeline BACKDROP_SAMPLE = builder(BLIT_SCREEN_SNIPPET)
                .withLocation(academy("pipeline/backdrop_sample"))
                .withFragmentShader(R.shaders.core.backdrop_sample)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("Sampler2", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("BackdropInfo", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .withColorTargetState(ColorTargetState.DEFAULT)
                .build();
        public static final RenderPipeline GLOW_BLEND = builder(BLIT_SCREEN_SNIPPET)
                .withLocation(academy("pipeline/glow_blend"))
                .withFragmentShader(R.shaders.core.glow_blend)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("BlurTexture1", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("BlurTexture2", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("BlurTexture3", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("GlowInfo", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
                .build();
        public static final RenderPipeline LEVEL_POS_COLOR_TRANGLES_ADDITIVE = builder(MATRICES_FOG_LIGHT_DIR_SNIPPET)
                .withLocation(academy("pipeline/level_pos_color_additive"))
                .withVertexShader(R.shaders.position_color)
                .withFragmentShader(R.shaders.position_color)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.ADDITIVE))
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                .withPrimitiveTopology(VertexFormat.Mode.TRIANGLES)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .build();
        public static final RenderPipeline MINE_DETECT_LINES = builder(LINES_SNIPPET)
                .withLocation(academy("pipeline/mine_detect_lines"))
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                .build();
        public static final RenderPipeline IMAGE = builder()
                .withLocation(academy("pipeline/image"))
                .withVertexShader(R.shaders.core.image)
                .withFragmentShader(R.shaders.core.image)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withCull(true)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .build();
        public static final RenderPipeline IMAGE_OPAQUE = builder()
                .withLocation(academy("pipeline/image_opaque"))
                .withVertexShader(R.shaders.position_tex_color)
                .withFragmentShader(R.shaders.position_tex_color)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withCull(true)
                .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_COLOR))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .build();
        public static final RenderPipeline IMAGE_PREMULTIPLIED_ALPHA = builder()
                .withLocation(academy("pipeline/image_premultiplied_alpha"))
                .withVertexShader(R.shaders.position_tex_color)
                .withFragmentShader(R.shaders.position_tex_color)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withCull(true)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .build();
        public static final RenderPipeline IMAGE_CIRCLE = builder()
                .withLocation(academy("pipeline/image_circle"))
                .withVertexShader(R.shaders.core.image)
                .withFragmentShader(R.shaders.core.image_circle)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withCull(true)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .build();
        public static final RenderPipeline IMAGE_MONOCHROME = builder()
                .withLocation(academy("pipeline/image_monochrome"))
                .withVertexShader(R.shaders.core.image)
                .withFragmentShader(R.shaders.core.image_monochrome)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withCull(true)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .build();
        public static final RenderPipeline SKILL_PROGRESS = builder()
                .withLocation(academy("pipeline/skill_progress"))
                .withVertexShader(R.shaders.core.image)
                .withFragmentShader(R.shaders.core.skill_progress)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("SkillProgress", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withCull(true)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .build();
        public static final RenderPipeline SKILL_NODE = skillNodePipeline(IMAGE, "skill_node");
        public static final RenderPipeline SKILL_NODE_ICON = skillNodePipeline(IMAGE_CIRCLE, "skill_node_icon");
        public static final RenderPipeline SKILL_NODE_PROGRESS = skillNodePipeline(SKILL_PROGRESS, "skill_node_progress");
        public static final RenderPipeline SKILL_LINE = IMAGE.toBuilder()
                .withLocation(academy("pipeline/skill_line"))
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN, false))
                .build();
        public static final RenderPipeline IMAGE_STENCIL_PREMULTIPLIED_ALPHA = builder()
                .withLocation(academy("pipeline/image_stencil_premultiplied_alpha"))
                .withVertexShader(R.shaders.position_tex_color)
                .withFragmentShader(R.shaders.position_tex_color)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withCull(true)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withDepthStencilState(
                        new DepthStencilState(
                                CompareOp.ALWAYS_PASS,
                                false,
                                0.0F,
                                0.0F,
                                new StencilTest(
                                        new StencilPerFaceTest(
                                                StencilOperation.KEEP,
                                                StencilOperation.KEEP,
                                                StencilOperation.REPLACE,
                                                CompareOp.ALWAYS_PASS
                                        ),
                                        0XFF,
                                        0XFF,
                                        1
                                )
                        )
                )
                .build();
        public static final RenderPipeline POS_COLOR = builder()
                .withLocation(academy("pipeline/pos_color"))
                .withVertexShader(R.shaders.position_color)
                .withFragmentShader(R.shaders.core.pos_color)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .build();
        public static final RenderPipeline SDF_SHARP_MARGIN = builder()
                .withLocation(academy("pipeline/sdf_sharp_margin"))
                .withVertexShader(R.shaders.position_tex)
                .withFragmentShader(R.shaders.core.sdf_sharp_margin)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("SdfUniforms", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
                .build();
        public static final RenderPipeline ROUNDED_RECT = builder()
                .withLocation(academy("pipeline/rounded_rect"))
                .withVertexShader(R.shaders.position_tex)
                .withFragmentShader(R.shaders.core.rounded_rect)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("RoundedRectUniforms", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
                .build();
        public static final RenderPipeline SDF_CIRCLE_GLOW = builder()
                .withLocation(academy("pipeline/sdf_circle_glow"))
                .withVertexShader(R.shaders.position_tex)
                .withFragmentShader(R.shaders.core.sdf_circle_glow)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("GlowUniforms", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
                .build();
        public static final RenderPipeline LEVEL_POS_TEX_COLOR = levelTexturedQuads("level_pos_tex_color", false);
        public static final RenderPipeline TRANSLUCENT_TERRAIN_MASK = levelTexturedQuads("translucent_terrain_mask", true);
        public static final RenderPipeline CLOUDROOM = builder()
                .withLocation(academy("pipeline/cloudroom"))
                .withVertexShader(academy("core/cloudroom"))
                .withFragmentShader(academy("core/cloudroom"))
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withCull(true)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                .build();
        public static final RenderPipeline TELEPORT_CURSOR = builder(MATRICES_FOG_LIGHT_DIR_SNIPPET)
                .withLocation(academy("pipeline/teleport_cursor"))
                .withVertexShader(R.shaders.position_tex_color)
                .withFragmentShader(R.shaders.position_tex_color)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                .build();
        public static final RenderPipeline LEVEL_POS_TEX_COLOR_NO_DEPTH_WRITE = builder(MATRICES_FOG_LIGHT_DIR_SNIPPET)
                .withLocation(academy("pipeline/level_pos_tex_color_no_depth_write"))
                .withVertexShader(R.shaders.position_tex_color)
                .withFragmentShader(R.shaders.position_tex_color)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                .build();
        public static final RenderPipeline IMAG_PHASE_PARTICLE_POST = builder(MATRICES_FOG_LIGHT_DIR_SNIPPET)
                .withLocation(academy("pipeline/imag_phase_particle_post"))
                .withVertexShader(R.shaders.position_tex_color)
                .withFragmentShader(R.shaders.position_tex_color)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withDepthStencilState(Optional.empty())
                .build();
        public static final RenderPipeline PLATINUM_COSMIC_WING = builder()
                .withLocation(academy("pipeline/platinum_cosmic_wing"))
                .withVertexShader(R.shaders.core.platinum_cosmic_wing)
                .withFragmentShader(R.shaders.core.platinum_cosmic_wing)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .build();
        public static final RenderPipeline PLATINUM_COSMIC_WING_NO_DEPTH_WRITE = builder()
                .withLocation(academy("pipeline/platinum_cosmic_wing_no_depth_write"))
                .withVertexShader(R.shaders.core.platinum_cosmic_wing)
                .withFragmentShader(R.shaders.core.platinum_cosmic_wing)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                .build();
        public static final RenderPipeline LEVEL_POS_COLOR_QUADS = builder(MATRICES_FOG_LIGHT_DIR_SNIPPET)
                .withLocation(academy("pipeline/level_pos_color_quads"))
                .withVertexShader(R.shaders.position_color)
                .withFragmentShader(R.shaders.position_color)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .build();
        public static final RenderPipeline LEVEL_POS_COLOR_QUADS_NO_DEPTH_WRITE =
                selectionPipeline("level_pos_color_quads_no_depth_write", CompareOp.LESS_THAN_OR_EQUAL);
        public static final RenderPipeline TARGET_SELECTION =
                selectionPipeline("target_selection", CompareOp.LESS_THAN_OR_EQUAL);
        public static final RenderPipeline TARGET_SELECTION_OCCLUDED =
                selectionPipeline("target_selection_occluded", CompareOp.GREATER_THAN);
        public static final RenderPipeline LEVEL_POS_COLOR_QUADS_ADDITIVE = builder(MATRICES_FOG_LIGHT_DIR_SNIPPET)
                .withLocation(academy("pipeline/level_pos_color_quads_additive"))
                .withVertexShader(R.shaders.position_color)
                .withFragmentShader(R.shaders.position_color)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.ADDITIVE))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                .build();
        public static final RenderPipeline LEVEL_POS_COLOR_TRANGLES = builder(MATRICES_FOG_LIGHT_DIR_SNIPPET)
                .withLocation(academy("pipeline/level_pos_color_trangles"))
                .withVertexShader(R.shaders.position_color)
                .withFragmentShader(R.shaders.position_color)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.TRIANGLES)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .build();
        public static final RenderPipeline DISTORTION_RING = builder()
                .withLocation(academy("pipeline/distortion_ring"))
                .withVertexShader(R.shaders.core.distortion_ring)
                .withFragmentShader(R.shaders.core.distortion_ring)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, VertexLayout.builder(0)
                        .addAttribute("Position", GpuFormat.RGB32_FLOAT)
                        .addAttribute("UV0", GpuFormat.RG32_FLOAT)
                        .addAttribute("Normal", GpuFormat.RGBA8_SNORM)
                        .build())
                .build();
        public static final RenderPipeline SPATIAL_DISTORTION = builder()
                .withLocation(academy("pipeline/spatial_distortion"))
                .withVertexShader(R.shaders.position_tex)
                .withFragmentShader(R.shaders.core.spatial_distortion)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("SpatialUniforms", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
                .build();
        private static final RenderPipeline.Snippet TEXT_SNIPPET = builder()
                .withVertexShader(R.shaders.core.msdf_text_instanced)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withCull(false)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withVertexBinding(0, DefaultVertexFormat.POSITION)
                .withVertexBinding(1, VertexLayout.builder(1)
                        .addAttribute("InstPos", GpuFormat.RGB32_FLOAT)
                        .addAttribute("InstBasis", GpuFormat.RGBA32_FLOAT)
                        .addAttribute("InstUVStart", GpuFormat.RG32_FLOAT)
                        .addAttribute("InstUVEnd", GpuFormat.RG32_FLOAT)
                        .addAttribute("InstColor", GpuFormat.RGBA32_FLOAT)
                        .addAttribute("InstFade", GpuFormat.RG32_FLOAT)
                        .build()
                )
                .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                .buildSnippet();
        public static final RenderPipeline MSDF_TEXT = builder(TEXT_SNIPPET)
                .withLocation(academy("pipeline/msdf_text"))
                .withFragmentShader(R.shaders.core.msdf_text)
                .withBindGroupLayout(
                        BindGroupLayout.builder()
                                .withUniform("MsdfUniforms", UniformType.UNIFORM_BUFFER)
                                .build()
                )
                .build();
        public static final RenderPipeline BITMAP_TEXT = builder(TEXT_SNIPPET)
                .withLocation(academy("pipeline/bitmap_text"))
                .withFragmentShader(R.shaders.core.bitmap_text)
                .build();

        private RenderPipelines() {
        }

        private static RenderPipeline skillNodePipeline(RenderPipeline image, String name) {
            return image.toBuilder()
                    .withLocation(academy("pipeline/" + name))
                    .withShaderDefine("WRITE_COVERAGE")
                    .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, true))
                    .build();
        }

        private static RenderPipeline levelTexturedQuads(String name, boolean cull) {
            return builder(MATRICES_FOG_LIGHT_DIR_SNIPPET)
                    .withLocation(academy("pipeline/" + name))
                    .withVertexShader(R.shaders.position_tex_color)
                    .withFragmentShader(R.shaders.position_tex_color)
                    .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                    .withCull(cull)
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                    .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                    .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                    .withDepthStencilState(DepthStencilState.DEFAULT)
                    .build();
        }

        private static RenderPipeline selectionPipeline(String name, CompareOp comparison) {
            return builder(MATRICES_FOG_LIGHT_DIR_SNIPPET)
                    .withLocation(academy("pipeline/" + name))
                    .withVertexShader(R.shaders.position_color)
                    .withFragmentShader(R.shaders.position_color)
                    .withCull(false)
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                    .withPrimitiveTopology(VertexFormat.Mode.QUADS)
                    .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                    .withDepthStencilState(new DepthStencilState(comparison, false))
                    .build();
        }

    }

    public abstract static class RenderTypes {
        public static final RenderType MINE_DETECT_LINES = create(
                "mine_detect_lines",
                RenderSetup.builder(RenderPipelines.MINE_DETECT_LINES)
                        .createRenderSetup()
        );

        public static final RenderType TELEPORT_CURSOR = create(
                "teleport_cursor",
                RenderSetup.builder(RenderPipelines.TELEPORT_CURSOR)
                        .withTexture(
                                "Sampler0", R.textures.teleport_cursor,
                                () -> Graphics.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
                        )
                        .sortOnUpload()
                        .createRenderSetup()
        );

        public static final RenderType STORM_WING = create(
                "storm_wing",
                RenderSetup.builder(Render.RenderPipelines.LEVEL_POS_TEX_COLOR)
                        .withTexture(
                                "Sampler0", R.textures.ability.accelerator.skill.storm_wing.effect.tornado_ring,
                                () -> Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
                        )
                        .sortOnUpload()
                        .createRenderSetup()
        );

        public static final RenderType BLACK_WING_FIRST_PERSON = create(
                "black_wing_first_person",
                RenderSetup.builder(Render.RenderPipelines.LEVEL_POS_TEX_COLOR_NO_DEPTH_WRITE)
                        .withTexture(
                                "Sampler0", R.textures.black_wing,
                                () -> Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
                        )
                        .sortOnUpload()
                        .createRenderSetup()
        );

        public static final RenderType IRON_SAND_FIRST_PERSON = create(
                "iron_sand_first_person",
                RenderSetup.builder(Render.RenderPipelines.LEVEL_POS_TEX_COLOR_NO_DEPTH_WRITE)
                        .withTexture("Sampler0", R.textures.iron_sand_arsenal_effect)
                        .sortOnUpload()
                        .createRenderSetup()
        );

        public static final RenderType WHITE_WING_FIRST_PERSON = create(
                "white_wing_first_person",
                RenderSetup.builder(Render.RenderPipelines.LEVEL_POS_TEX_COLOR_NO_DEPTH_WRITE)
                        .withTexture(
                                "Sampler0", R.textures.white_wing,
                                () -> Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
                        )
                        .sortOnUpload()
                        .createRenderSetup()
        );

        public static final RenderType PLATINUM_WING_FIRST_PERSON = create(
                "platinum_wing_first_person",
                RenderSetup.builder(Render.RenderPipelines.PLATINUM_COSMIC_WING_NO_DEPTH_WRITE)
                        .withTexture(
                                "Sampler0", R.textures.white_wing,
                                () -> Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
                        )
                        .withTexture(
                                "Sampler1", R.textures.platinum_wing_starfield,
                                () -> Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
                        )
                        .sortOnUpload()
                        .createRenderSetup()
        );

        public static final RenderType PLATINUM_WING_BYPASS = create(
                "platinum_wing_bypass",
                RenderSetup.builder(Render.RenderPipelines.PLATINUM_COSMIC_WING_NO_DEPTH_WRITE)
                        .withTexture(
                                "Sampler0", R.textures.white_wing,
                                () -> Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
                        )
                        .withTexture(
                                "Sampler1", R.textures.platinum_wing_starfield,
                                () -> Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
                        )
                        .sortOnUpload()
                        .createRenderSetup()
        );

        @SuppressWarnings("deprecation")
        public static final RenderType IMAG_PHASE_PARTICLE_POST = create(
                "imag_phase_particle_post",
                RenderSetup.builder(RenderPipelines.IMAG_PHASE_PARTICLE_POST)
                        .withTexture(
                                "Sampler0", TextureAtlas.LOCATION_PARTICLES,
                                () -> Graphics.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
                        )
                        .createRenderSetup()
        );

        public static final RenderType ARC = create(
                "arc",
                RenderSetup.builder(RenderPipelines.LEVEL_POS_TEX_COLOR)
                        .withTexture(
                                "Sampler0", R.textures.ability.electromaster.skill.arc_generate.effect.line_segment,
                                () -> Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
                        )
                        .sortOnUpload()
                        .createRenderSetup()
        );

        public static final RenderType TARGET_SELECTION = create(
                "target_selection",
                RenderSetup.builder(RenderPipelines.TARGET_SELECTION).sortOnUpload().createRenderSetup()
        );

        public static final RenderType TARGET_SELECTION_OCCLUDED = create(
                "target_selection_occluded",
                RenderSetup.builder(RenderPipelines.TARGET_SELECTION_OCCLUDED).sortOnUpload().createRenderSetup()
        );

        public static final RenderType POS_COLOR_QUADS = create(
                "pos_color_quads",
                RenderSetup.builder(RenderPipelines.LEVEL_POS_COLOR_QUADS)
                        .sortOnUpload()
                        .createRenderSetup()
        );

        public static final RenderType POS_COLOR_QUADS_NO_DEPTH_WRITE = create(
                "pos_color_quads_no_depth_write",
                RenderSetup.builder(RenderPipelines.LEVEL_POS_COLOR_QUADS_NO_DEPTH_WRITE)
                        .sortOnUpload()
                        .createRenderSetup()
        );

        public static final RenderType POS_COLOR_QUADS_GLOW_ADDITIVE = create(
                "pos_color_quads_glow_additive",
                RenderSetup.builder(RenderPipelines.LEVEL_POS_COLOR_QUADS_ADDITIVE)
                        .createRenderSetup()
        );

        public static final RenderType POS_COLOR_TRANGLES = create(
                "pos_color_trangles",
                RenderSetup.builder(RenderPipelines.LEVEL_POS_COLOR_TRANGLES)
                        .createRenderSetup()
        );

        public static final RenderType POS_COLOR_TRANGLES_GLOW_ADDITIVE = create(
                "pos_color_trangles_glow_additive",
                RenderSetup.builder(RenderPipelines.LEVEL_POS_COLOR_TRANGLES_ADDITIVE)
                        .createRenderSetup()
        );

        public static final RenderType POS_COLOR_TRANGLES_GLOW = create(
                "pos_color_trangles_glow",
                RenderSetup.builder(RenderPipelines.LEVEL_POS_COLOR_TRANGLES)
                        .createRenderSetup()
        );

        public static final RenderType POS_COLOR_QUADS_GLOW_POST = create(
                "pos_color_quads_glow_post",
                RenderSetup.builder(RenderPipelines.LEVEL_POS_COLOR_QUADS)
                        .createRenderSetup()
        );
        public static final RenderType DISTORTION_RING;
        public static final RenderType ABILITY_DEVELOPER = entityTranslucent(R.textures.model.ability_developer);
        public static final RenderType CAT_ENGINE = entityTranslucent(R.textures.item.cat_engine);
        public static final RenderType CLEANING_ROBOT = entitySolid(R.textures.model.cleaning_robot);

        static {
            for (var type : new RenderType[]{
                    IMAG_PHASE_PARTICLE_POST,
                    ARC, POS_COLOR_QUADS_GLOW_ADDITIVE,
                    POS_COLOR_TRANGLES_GLOW_ADDITIVE,
                    POS_COLOR_TRANGLES_GLOW,
                    POS_COLOR_QUADS_GLOW_POST
            }) {
                registerOutputTarget(type, GlowEffect::glowTarget);
            }
        }

        static {
            DISTORTION_RING = create(
                    "distortion_ring",
                    RenderSetup.builder(RenderPipelines.DISTORTION_RING)
                            .withTexture("Sampler0", () -> Graphics.colorView(PostEffect.MAIN_SCENE),
                                    () -> Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR))
                            .createRenderSetup()
            );
        }

        private RenderTypes() {
        }

    }
}
