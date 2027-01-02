package org.academy.api.client.render.vfxgraph.render;

import com.google.common.collect.MapMaker;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.IndexType;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.*;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.academy.api.client.compatibility.IrisIntegration;
import org.academy.api.client.render.vfxgraph.arc.ArcBuffer;
import org.academy.api.client.render.vfxgraph.arc.ArcCurve;
import org.academy.api.client.render.vfxgraph.arc.BlenderArcCurves;
import org.academy.api.client.render.vfxgraph.arc.CurveToMeshBuilder;
import org.academy.api.client.render.vfxgraph.runtime.VfxCleanup;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.academy.api.client.render.vfxgraph.sim.CurveStripBuffer;
import org.academy.api.client.render.vfxgraph.shape.SurfaceDetailSelector;
import org.academy.api.client.resources.R;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.BufferUtils;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.Function;

public final class VfxGraphRenderer implements AutoCloseable {
    private static final int INSTANCE_STRIDE = (3 + 3 + 1 + 4 + 1 + 1 + 1) * 4;
    private static final int MATERIAL_INSTANCE_STRIDE = INSTANCE_STRIDE + (3 + 4 + 1) * 4;
    private static final int CAMERA_UBO_SIZE = 2 * 64;
    private static final int INITIAL_INSTANCES = 4096;
    private static final int INITIAL_VERTICES = 16384;
    private static final int NOISE_SIZE = 256;
    private static final int ARC_LIGHTNING_UBO_SIZE = 16;

    private static final VertexFormat INSTANCE_FORMAT = VertexFormat.builder(1)
            .addAttribute("InstancePos", GpuFormat.RGB32_FLOAT)
            .addAttribute("InstanceVel", GpuFormat.RGB32_FLOAT)
            .addAttribute("InstanceSize", GpuFormat.R32_FLOAT)
            .addAttribute("InstanceColor", GpuFormat.RGBA32_FLOAT)
            .addAttribute("InstanceRot", GpuFormat.R32_FLOAT)
            .addAttribute("InstanceSeed", GpuFormat.R32_FLOAT)
            .addAttribute("InstanceAge", GpuFormat.R32_FLOAT)
            .build();
    private static final VertexFormat POSITION_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .build();
    private static final VertexFormat MATERIAL_INSTANCE_FORMAT = VertexFormat.builder(1)
            .addAttribute("InstancePos", GpuFormat.RGB32_FLOAT)
            .addAttribute("InstanceVel", GpuFormat.RGB32_FLOAT)
            .addAttribute("InstanceSize", GpuFormat.R32_FLOAT)
            .addAttribute("InstanceColor", GpuFormat.RGBA32_FLOAT)
            .addAttribute("InstanceRot", GpuFormat.R32_FLOAT)
            .addAttribute("InstanceSeed", GpuFormat.R32_FLOAT)
            .addAttribute("InstanceAge", GpuFormat.R32_FLOAT)
            .addAttribute("InstanceNormal", GpuFormat.RGB32_FLOAT)
            .addAttribute("InstanceClipPlane", GpuFormat.RGBA32_FLOAT)
            .addAttribute("InstancePenetration", GpuFormat.R32_FLOAT)
            .build();
    private static final VertexFormat SIMPLE_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA32_FLOAT)
            .build();
    private static final VertexFormat CURVE_STRIP_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA32_FLOAT)
            .build();
    private static final BindGroupLayout CAMERA_BIND_GROUP = BindGroupLayout.builder()
            .withUniform("GraphCamera", UniformType.UNIFORM_BUFFER)
            .build();
    private static final BindGroupLayout ARC_BIND_GROUP = BindGroupLayout.builder()
            .withUniform("GraphCamera", UniformType.UNIFORM_BUFFER)
            .withUniform("ArcLightning", UniformType.UNIFORM_BUFFER)
            .build();
    private static final BindGroupLayout NOISE_BIND_GROUP = BindGroupLayout.builder()
            .withUniform("GraphCamera", UniformType.UNIFORM_BUFFER)
            .withSampler("Sampler0")
            .withSampler("Sampler1")
            .build();
    private static final Vector4f CLEAR_COLOR = new Vector4f(0.07f, 0.08f, 0.1f, 1f);
    private final float[] worldScratch = new float[3];
    private final float[] clipScratch = new float[4];
    private final FrustumIntersection particleFrustum = new FrustumIntersection();
    private final Matrix4f particleProjection = new Matrix4f();
    private int[] selectedParticles = new int[4096];

    public record SurfaceMesh(float[] triangles, float r, float g, float b, float a) {
    }

    private record PipelineKey(RenderSpec.Geometry geometry, RenderSpec.Blend blend, Identifier vertexShader,
                               Identifier fragmentShader, boolean ignoreDepthTest) {}
    private record ArcPipelineKey(Identifier vertexShader, Identifier fragmentShader, boolean bloomPass) {}
    private static final Map<PipelineKey, RenderPipeline> DESCRIPTORS = new MapMaker().weakValues().makeMap();
    private static final Map<ArcPipelineKey, RenderPipeline> ARC_DESCRIPTORS = new MapMaker().weakValues().makeMap();
    private final VfxResources resources = new VfxResources();
    private boolean closed;
    private final GpuBuffer quadBuffer;
    private final GpuBuffer cubeBuffer;
    private final GpuBuffer[] materialGridBuffers = new GpuBuffer[3];
    private long instancedDrawCalls;
    private long drawnInstances;
    private long materialTriangles;
    private long uploadedInstanceBytes;
    private long zeroAlphaSkipped;

    /** Monotonic actual submission counters; snapshots allocate only when explicitly requested. */
    public record InstancingStatistics(long drawCalls, long instances, long materialTriangles,
                                      long uploadedBytes, long zeroAlphaSkipped) { }
    public InstancingStatistics instancingStatistics() {
        return new InstancingStatistics(instancedDrawCalls, drawnInstances, materialTriangles,
                uploadedInstanceBytes, zeroAlphaSkipped);
    }
    private final GpuBuffer cameraUbo;
    private final GpuTexture noiseTexture;
    private final GpuTextureView noiseView;
    private final GpuSampler noiseSampler;
    private final SceneDepth sceneDepth = new SceneDepth();
    private final GpuTexture farTexture;
    private final GpuTextureView farView;
    private final GpuSampler depthSampler;
    private @Nullable GpuBuffer instanceBuffer;
    private @Nullable ByteBuffer instanceData;
    private int instanceCapacity;
    private @Nullable GpuBuffer lineBuffer;
    private @Nullable ByteBuffer lineData;
    private int lineCapacity;
    private final GpuBuffer arcLightningUbo;
    private static final VertexFormat ARC_TUBE_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Normal", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA32_FLOAT)
            .build();
    private @Nullable RenderPipeline surfacePipeline;
    private @Nullable GpuBuffer surfaceBuffer;
    private @Nullable ByteBuffer surfaceData;
    private int surfaceCapacity;
    private @Nullable GpuBuffer arcTubeVertexBuffer;
    private @Nullable GpuBuffer arcTubeIndexBuffer;
    private @Nullable ByteBuffer arcVertexStaging;
    private @Nullable ByteBuffer arcIndexStaging;
    private int arcTubeVertexCapacity;
    private int arcTubeIndexCapacity;
    private @Nullable ArcBuffer arcBuffer;
    private @Nullable CurveStripBuffer curveStripBuffer;
    private @Nullable GpuBuffer curveStripVertexBuffer;
    private @Nullable ByteBuffer curveStripData;
    private final @Nullable Function<Identifier, GpuTextureView> textureLoader;
    private final Map<Identifier, GpuTextureView> loadedTextures = new HashMap<>();

    public VfxGraphRenderer() {
        this(null);
    }

    /** Standalone hosts supply their texture cache; returned views remain owned by the host. */
    public VfxGraphRenderer(@Nullable Function<Identifier, GpuTextureView> textureLoader) {
        this.textureLoader = textureLoader;
        var device = RenderSystem.getDevice();

        try {
            quadBuffer = resources.own(device.createBuffer(() -> "VfxGraph Quad", GpuBuffer.USAGE_VERTEX, buildQuad()));
            cubeBuffer = resources.own(device.createBuffer(() -> "VfxGraph Cube", GpuBuffer.USAGE_VERTEX, buildCube()));
            for (int detail = 0; detail < materialGridBuffers.length; detail++) {
                int level = detail;
                materialGridBuffers[detail] = resources.own(device.createBuffer(() -> "VfxGraph Material Grid " + level,
                        GpuBuffer.USAGE_VERTEX, buildMaterialGrid(SurfaceDetailSelector.gridX(detail), SurfaceDetailSelector.gridY(detail))));
            }
            cameraUbo = resources.own(device.createBuffer(
                    () -> "VfxGraph Camera", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, CAMERA_UBO_SIZE));
            noiseTexture = resources.own(device.createTexture(
                    () -> "VfxGraph Noise", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM, NOISE_SIZE, NOISE_SIZE, 1, 1));
            noiseView = resources.own(device.createTextureView(noiseTexture));
            noiseSampler = resources.own(device.createSampler(
                    AddressMode.REPEAT, AddressMode.REPEAT, FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.empty()));
            var noiseBytes = buildNoiseTile();
            device.createCommandEncoder().writeToTexture(noiseTexture, noiseBytes, 0, 0, 0, 0, NOISE_SIZE, NOISE_SIZE);
            farTexture = resources.own(device.createTexture(
                    () -> "VfxGraph FarDepth", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.R32_FLOAT, 1, 1, 1, 1));
            farView = resources.own(device.createTextureView(farTexture));
            var farBytes = BufferUtils.createByteBuffer(4);
            farBytes.putFloat(0f).flip();
            device.createCommandEncoder().writeToTexture(farTexture, farBytes, 0, 0, 0, 0, 1, 1);
            depthSampler = resources.own(device.createSampler(
                    AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.NEAREST, FilterMode.NEAREST, 1, OptionalDouble.empty()));
            instanceBuffer = device.createBuffer(
                    () -> "VfxGraph Instances",
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                    (long) MATERIAL_INSTANCE_STRIDE * INITIAL_INSTANCES);
            instanceCapacity = INITIAL_INSTANCES;
            lineBuffer = device.createBuffer(
                    () -> "VfxGraph Line",
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                    (long) SIMPLE_FORMAT.getVertexSize() * INITIAL_VERTICES);
            lineCapacity = INITIAL_VERTICES;
            arcLightningUbo = resources.own(device.createBuffer(
                    () -> "VfxGraph Arc Lightning", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, ARC_LIGHTNING_UBO_SIZE));
            writeArcLightning(device, RenderSpec.ArcRender.DEFAULT.emission(), false);
            arcTubeVertexBuffer = device.createBuffer(
                    () -> "VfxGraph Arc Tube Vertices",
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                    (long) ARC_TUBE_FORMAT.getVertexSize() * 512);
            arcTubeVertexCapacity = 512;
            arcTubeIndexBuffer = device.createBuffer(
                    () -> "VfxGraph Arc Tube Indices",
                    GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST,
                    1024L * 4);
            arcTubeIndexCapacity = 1024;
            surfaceBuffer = device.createBuffer(
                    () -> "VfxGraph Surface",
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                    (long) SIMPLE_FORMAT.getVertexSize() * 1024);
            surfaceCapacity = 1024;
        } catch (RuntimeException | Error failure) {
            try {
                close();
            } catch (RuntimeException | Error cleanup) {
                if (failure != cleanup) failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * @param ignoreDepthTest when true, depth compare is ALWAYS (still no depth write). Used with
     *                        {@link WorldTransform#ignoreSceneDepth()} so trail billboards are not
     *                        discarded when the main depth attachment is near-cleared or stale at
     *                        late world-compose time — soft-particle farView alone is not enough.
     */
    static RenderPipeline descriptorFor(RenderSpec spec, boolean ignoreDepthTest) {
        var key = new PipelineKey(spec.geometry(), spec.blend(), spec.vertexShader(), spec.fragmentShader(), ignoreDepthTest);
        return DESCRIPTORS.computeIfAbsent(key, s -> {
            var bindGroup = switch (s.geometry()) {
                case QUAD, MATERIAL_SURFACE -> NOISE_BIND_GROUP;
                case ARC -> ARC_BIND_GROUP;
                default -> CAMERA_BIND_GROUP;
            };
            var blend = blendFor(spec);
            var vertexFormat = switch (s.geometry()) {
                case LINE, RIBBON -> SIMPLE_FORMAT;
                case CURVE_STRIP -> CURVE_STRIP_FORMAT;
                case ARC -> ARC_TUBE_FORMAT;
                default -> POSITION_FORMAT;
            };
            var instanceFormat = s.geometry() == RenderSpec.Geometry.LINE || s.geometry() == RenderSpec.Geometry.RIBBON
                    || s.geometry() == RenderSpec.Geometry.ARC
                    || s.geometry() == RenderSpec.Geometry.CURVE_STRIP
                    ? null
                    : s.geometry() == RenderSpec.Geometry.MATERIAL_SURFACE ? MATERIAL_INSTANCE_FORMAT : INSTANCE_FORMAT;
            var locationName = "vfx_graph_" + (ignoreDepthTest ? "nodepth_" : "")
                    + s.geometry().name().toLowerCase(Locale.ROOT)
                    + "_" + s.blend().name().toLowerCase(Locale.ROOT)
                    + "_" + shaderName(s.vertexShader()) + "_" + shaderName(s.fragmentShader());
            return buildPipeline(locationName, s.vertexShader(), s.fragmentShader(),
                    bindGroup, vertexFormat, instanceFormat, blend, topology(s.geometry()), ignoreDepthTest);
        });
    }

    private static String shaderName(Identifier id) {
        return id.getNamespace() + "/" + id.getPath();
    }

    private static PrimitiveTopology topology(RenderSpec.Geometry geometry) {
        return switch (geometry) {
            case LINE -> PrimitiveTopology.DEBUG_LINES;
            case ARC, CURVE_STRIP -> PrimitiveTopology.TRIANGLES;
            default -> PrimitiveTopology.QUADS;
        };
    }

    /** Curve-strip fragments carry straight alpha, including graph-authored fades and soft edges. */
    static BlendFunction blendFor(RenderSpec spec) {
        if (spec.blend() == RenderSpec.Blend.TRANSLUCENT) return BlendFunction.TRANSLUCENT;
        return spec.geometry() == RenderSpec.Geometry.CURVE_STRIP ? BlendFunction.LIGHTNING : BlendFunction.ADDITIVE;
    }

    static RenderPipeline arcTubePipeline(RenderSpec spec, boolean bloomPass) {
        var key = new ArcPipelineKey(spec.vertexShader(), spec.fragmentShader(), bloomPass);
        return ARC_DESCRIPTORS.computeIfAbsent(key, k -> {
            var suffix = shaderName(k.vertexShader()) + "_" + shaderName(k.fragmentShader());
            var location = "vfx_graph_arc_tube_" + (k.bloomPass() ? "bloom_" : "main_") + suffix;
            return buildPipeline(location, k.vertexShader(), k.fragmentShader(),
                    ARC_BIND_GROUP, ARC_TUBE_FORMAT, null,
                    k.bloomPass() ? BlendFunction.ADDITIVE : BlendFunction.TRANSLUCENT,
                    PrimitiveTopology.TRIANGLES, false);
        });
    }

    private RenderPipeline surfacePipeline() {
        if (surfacePipeline == null) {
            surfacePipeline = buildPipeline("vfx_graph_surface",
                    R.shaders.core.vfxgraph_surface, R.shaders.core.vfxgraph_surface,
                    CAMERA_BIND_GROUP, SIMPLE_FORMAT, null,
                    BlendFunction.TRANSLUCENT, PrimitiveTopology.TRIANGLES, false);
            RenderSystem.getDevice().precompilePipeline(surfacePipeline);
        }
        return surfacePipeline;
    }

    private void writeArcLightning(GpuDevice device, float emission, boolean bloomPass) {
        try (var stack = MemoryStack.stackPush()) {
            var builder = Std140Builder.onStack(stack, ARC_LIGHTNING_UBO_SIZE);
            builder.putVec4(new Vector4f(0f, bloomPass ? 1f : 0f, emission, 0f));
            device.createCommandEncoder().writeToBuffer(arcLightningUbo.slice(), builder.get());
        }
    }

    private static RenderPipeline buildPipeline(
            String name, Identifier vs, Identifier fs,
            BindGroupLayout bindGroup, VertexFormat vertexFormat, @Nullable VertexFormat instanceFormat,
            BlendFunction blend, PrimitiveTopology topology, boolean ignoreDepthTest
    ) {
        var builder = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("academy", "pipeline/" + name))
                .withVertexShader(vs)
                .withFragmentShader(fs)
                .withBindGroupLayout(bindGroup)
                .withCull(false)
                // 深度测试：与 Minecraft 主渲染一致的反向 Z（近=1.0/远=0.0，GEQUAL 通过），
                // 粒子与场景正确遮挡（不写深度——半透明粒子彼此不遮挡）。
                // ignoreDepthTest：晚合成时深度附件可能已近清/失效，GEQUAL 会整批灭掉粒子。
                .withDepthStencilState(new DepthStencilState(
                        ignoreDepthTest ? CompareOp.ALWAYS_PASS : CompareOp.GREATER_THAN_OR_EQUAL,
                        false))
                .withColorTargetState(new ColorTargetState(blend))
                .withPrimitiveTopology(topology)
                .withVertexBinding(0, vertexFormat);
        if (instanceFormat != null) {
            builder.withVertexBinding(1, instanceFormat);
        }
        return builder.build();
    }

    public void setArcBuffer(@Nullable ArcBuffer buffer) {
        this.arcBuffer = buffer;
    }

    public void setCurveStripBuffer(@Nullable CurveStripBuffer buffer) {
        curveStripBuffer = buffer;
    }

    public void render(GpuTextureView target, @Nullable GpuTextureView depth, ParticleBuffer buffer, GraphCamera camera, boolean clear) {
        render(target, depth, buffer, camera, clear, List.of(RenderSpec.DEFAULT), WorldTransform.identity(), false, List.of());
    }

    public void render(GpuTextureView target, @Nullable GpuTextureView depth, ParticleBuffer buffer, GraphCamera camera, boolean clear, RenderSpec spec) {
        render(target, depth, buffer, camera, clear, List.of(spec), WorldTransform.identity(), false, List.of());
    }

    public void render(GpuTextureView target, @Nullable GpuTextureView depth, ParticleBuffer buffer, GraphCamera camera, boolean clear,
                       List<RenderSpec> specs) {
        render(target, depth, buffer, camera, clear, specs, WorldTransform.identity(), false, List.of());
    }

    public void render(GpuTextureView target, @Nullable GpuTextureView depth, ParticleBuffer buffer, GraphCamera camera, boolean clear,
                       List<RenderSpec> specs, WorldTransform transform) {
        render(target, depth, buffer, camera, clear, specs, transform, false, List.of());
    }

    public void render(GpuTextureView target, @Nullable GpuTextureView depth, ParticleBuffer buffer,
                       GraphCamera camera, boolean clear, List<RenderSpec> specs, WorldTransform transform, boolean bloomPass) {
        render(target, depth, buffer, camera, clear, specs, transform, bloomPass, List.of());
    }

    public void render(GpuTextureView target, @Nullable GpuTextureView depth, ParticleBuffer buffer,
                       GraphCamera camera, boolean clear, List<RenderSpec> specs, WorldTransform transform, boolean bloomPass,
                       List<SurfaceMesh> surfaces) {
        var device = RenderSystem.getDevice();
        var count = buffer.count();
        var hasSurfaces = surfaces != null && !surfaces.isEmpty();

        if (count == 0 && (arcBuffer == null || arcBuffer.count() == 0)
                && (curveStripBuffer == null || curveStripBuffer.count() == 0) && !hasSurfaces) {
            if (clear) clearTarget(device, target, depth);
            return;
        }

        particleFrustum.set(particleProjection.set(camera.projection()).mul(camera.viewRotation()));
        writeCamera(device, camera);
        var encoder = device.createCommandEncoder();
        var preClearedDepth = false;
        var shaderPackInUse = IrisIntegration.isShaderPackInUse();
        var useSceneDepth = !transform.ignoreSceneDepth() && specs.stream().anyMatch(s -> sceneDepthUsable(s, shaderPackInUse));
        if (useSceneDepth && depth != null) {
            if (clear) {
                encoder.clearDepthTexture(depth.texture(), 0.0);
                preClearedDepth = true;
            }
            sceneDepth.copyFrom(depth);
        }
        var clearDepth = depth != null && clear && !preClearedDepth ? OptionalDouble.of(0.0) : OptionalDouble.empty();
        try (var renderPass = encoder.createRenderPass(
                () -> "VfxGraph " + specs, target,
                clear ? Optional.of(CLEAR_COLOR) : Optional.empty(),
                depth, clearDepth
        )) {
            if (hasSurfaces) {
                drawSurfaces(renderPass, surfaces, camera);
            }
            for (var spec : specs) {
                if (bloomPass && !spec.feedsBloom()) continue;
                switch (spec.geometry()) {
                    case MESH -> drawInstanced(renderPass, buffer, camera, cubeBuffer, transform, spec);
                    case MATERIAL_SURFACE -> drawInstanced(renderPass, buffer, camera, materialGridBuffers[0], transform, spec);
                    case LINE, RIBBON -> drawTrail(renderPass, buffer, camera, spec, transform);
                    case CURVE_STRIP -> drawCurveStrips(renderPass, camera, transform, spec);
                    case ARC -> {
                        if (arcBuffer != null && arcBuffer.count() > 0) {
                            drawArcTubes(renderPass, arcBuffer, camera, transform, bloomPass, spec);
                        }
                    }
                    default -> drawInstanced(renderPass, buffer, camera, quadBuffer, transform, spec);
                }
            }
        }
    }

    private void drawCurveStrips(RenderPass pass, GraphCamera camera, WorldTransform transform, RenderSpec spec) {
        var strips = curveStripBuffer;
        if (strips == null) return;
        int vertices = CurveStripMesh.vertexCount(strips, spec);
        if (vertices == 0) return;
        var mesh = new SequentialMesh(topology(spec.geometry()), CURVE_STRIP_FORMAT, vertices);
        int bytes = mesh.bytes();
        if (curveStripVertexBuffer == null || curveStripVertexBuffer.size() < bytes) {
            var previous = curveStripVertexBuffer;
            int capacity = Math.max(bytes, bytes + bytes / 2);
            var staging = BufferUtils.createByteBuffer(capacity);
            curveStripVertexBuffer = RenderSystem.getDevice().createBuffer(() -> "VfxGraph Curve Strips",
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, capacity);
            curveStripData = staging;
            if (previous != null) previous.close();
        }
        var data = Objects.requireNonNull(curveStripData);
        data.clear();
        CurveStripMesh.write(strips, spec, transform, camera.position(), data);
        mesh.validate(data.position());
        data.flip();
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(curveStripVertexBuffer.slice(0, bytes), data);
        pass.setPipeline(descriptorFor(spec, transform.ignoreSceneDepth()));
        pass.setUniform("GraphCamera", cameraUbo.slice());
        pass.setVertexBuffer(0, curveStripVertexBuffer.slice(0, bytes));
        pass.setVertexBuffer(1, null);
        mesh.draw(pass, 1);
        instancedDrawCalls++;
        materialTriangles += vertices / 3;
        uploadedInstanceBytes += bytes;
    }


    private static float arcLight(ArcCurve arc) {
        var lifetime = Math.max(1e-3f, arc.lifetime());
        var ageFrac = Math.clamp(arc.age() / lifetime, 0f, 1f);
        if (arc.sparkVelocity() != null) {
            return BlenderArcCurves.sample(
                    BlenderArcCurves.PARTICLE_LIFE, ageFrac);
        }
        if (arc.flatRadius()) {
            return BlenderArcCurves.sample(
                    BlenderArcCurves.CONTACT_RADIUS_AGE, ageFrac);
        }
        if (arc.hasArchBase()) {
            return BlenderArcCurves.sample(
                    BlenderArcCurves.LIGHT, ageFrac) + 0.33f;
        }
        return BlenderArcCurves.sample(BlenderArcCurves.FLICKER, ageFrac);
    }

    public void drawArcTubes(
            RenderPass pass,
            @Nullable ArcBuffer arcBuffer,
            GraphCamera camera, WorldTransform transform, boolean bloomPass,
            RenderSpec spec
    ) {
        if (arcBuffer == null || arcBuffer.count() == 0) return;

        var device = RenderSystem.getDevice();
        var arcRender = spec.arc();

        int totalVerts = 0, totalIndices = 0;
        int segRes = Math.clamp(arcRender.segments(), 3, 16);
        for (int a = 0; a < arcBuffer.count(); a++) {
            if (!spec.matchesArcLayer(arcBuffer.arc(a).layer())) continue;
            var size = CurveToMeshBuilder.measure(arcBuffer.arc(a), segRes);
            totalVerts += size.vertices();
            totalIndices += size.indices();
        }
        if (totalVerts == 0) return;
        long vertexBytes = (long) totalVerts * ARC_TUBE_FORMAT.getVertexSize();
        long indexBytes = (long) totalIndices * 4;
        if (arcTubeVertexBuffer == null || vertexBytes > arcTubeVertexBuffer.size()) growArc2TubeBuffer(totalVerts);
        if (arcTubeIndexBuffer == null || indexBytes > arcTubeIndexBuffer.size()) growArc2TubeIndexBuffer(totalIndices);
        arcVertexStaging = ensureArcStaging(arcVertexStaging, Math.toIntExact(vertexBytes));
        arcIndexStaging = ensureArcStaging(arcIndexStaging, Math.toIntExact(indexBytes));
        var vertexData = arcVertexStaging;
        var indexData = arcIndexStaging;
        writeArcMesh(arcBuffer, spec, camera.position(), transform, vertexData, indexData);
        vertexData.flip();
        indexData.flip();

        var writeEncoder = device.createCommandEncoder();
        writeEncoder.writeToBuffer(Objects.requireNonNull(arcTubeVertexBuffer).slice(0, vertexBytes), vertexData);
        writeEncoder.writeToBuffer(Objects.requireNonNull(arcTubeIndexBuffer).slice(0, indexBytes), indexData);

        writeArcLightning(device, arcRender.emission(), bloomPass);

        var pipeline = arcTubePipeline(spec, bloomPass);
        pass.setPipeline(pipeline);
        pass.setUniform("GraphCamera", cameraUbo.slice());
        pass.setUniform("ArcLightning", arcLightningUbo.slice());
        pass.setVertexBuffer(0, Objects.requireNonNull(arcTubeVertexBuffer).slice(0, vertexBytes));
        pass.setVertexBuffer(1, null);
        pass.setIndexBuffer(Objects.requireNonNull(arcTubeIndexBuffer), IndexType.INT);
        pass.drawIndexed(totalIndices, 1, 0, 0, 0);
    }

    private static ByteBuffer ensureArcStaging(@Nullable ByteBuffer buffer, int needed) {
        if (buffer == null || buffer.capacity() < needed) {
            int capacity = Math.max(needed, buffer == null ? 65536 : Math.multiplyExact(buffer.capacity(), 2));
            var replacement = MemoryUtil.memAlloc(capacity);
            if (buffer != null) MemoryUtil.memFree(buffer);
            buffer = replacement;
        }
        buffer.clear();
        return buffer;
    }

    static void writeArcMesh(ArcBuffer arcs, RenderSpec spec, Vector3f camera, WorldTransform transform,
                             ByteBuffer vertices, ByteBuffer indices) {
        var style = spec.arc();
        var segments = Math.clamp(style.segments(), 3, 16);
        var writer = new ArcVertexWriter(camera, transform, style.overallScale());
        int baseVertex = 0;
        for (int i = 0; i < arcs.count(); i++) {
            var arc = arcs.arc(i);
            if (!spec.matchesArcLayer(arc.layer())) continue;
            var light = arcLight(arc);
            baseVertex += CurveToMeshBuilder.append(arc, segments,
                    arc.r() * light, arc.g() * light, arc.b() * light, arc.a(),
                    style.branchBrightnessScale(), vertices, indices, baseVertex, writer);
        }
    }

    private static final class ArcVertexWriter implements CurveToMeshBuilder.PositionNormalWriter {
        private final Vector3f camera;
        private final WorldTransform transform;
        private final float scale;
        private final boolean identity;
        private final float[] scratch = new float[3];

        ArcVertexWriter(Vector3f camera, WorldTransform transform, float scale) {
            this.camera = camera;
            this.transform = transform;
            this.scale = scale;
            identity = transform.isIdentity();
        }

        @Override
        public void write(ByteBuffer out, int at, float x, float y, float z, float nx, float ny, float nz) {
            x *= scale;
            y *= scale;
            z *= scale;
            if (!identity) {
                transform.apply(x, y, z, scratch);
                x = scratch[0];
                y = scratch[1];
                z = scratch[2];
                transform.applyDirection(nx, ny, nz, scratch);
                var length = (float) Math.sqrt(scratch[0] * scratch[0] + scratch[1] * scratch[1] + scratch[2] * scratch[2]);
                if (length > 1e-6f) {
                    nx = scratch[0] / length;
                    ny = scratch[1] / length;
                    nz = scratch[2] / length;
                }
            }
            out.putFloat(at, x - camera.x).putFloat(at + 4, y - camera.y).putFloat(at + 8, z - camera.z);
            out.putFloat(at + 12, nx).putFloat(at + 16, ny).putFloat(at + 20, nz);
        }
    }

    private void growArc2TubeBuffer(int requiredVertices) {
        var newCapacity = Math.max(requiredVertices, arcTubeVertexCapacity * 2);
        var old = arcTubeVertexBuffer;
        arcTubeVertexBuffer = RenderSystem.getDevice().createBuffer(
                () -> "VfxGraph Arc Tube Vertices",
                GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                (long) ARC_TUBE_FORMAT.getVertexSize() * newCapacity);
        arcTubeVertexCapacity = newCapacity;
        if (old != null) old.close();
    }

    private void growArc2TubeIndexBuffer(int requiredIndices) {
        var newCapacity = Math.max(requiredIndices, arcTubeIndexCapacity * 2);
        var old = arcTubeIndexBuffer;
        arcTubeIndexBuffer = RenderSystem.getDevice().createBuffer(
                () -> "VfxGraph Arc Tube Indices",
                GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST,
                (long) newCapacity * 4);
        arcTubeIndexCapacity = newCapacity;
        if (old != null) old.close();
    }

    private void drawInstanced(
            RenderPass pass,
            ParticleBuffer buffer, GraphCamera camera, GpuBuffer shapeBuffer, WorldTransform transform,
            RenderSpec spec
    ) {
        var count = buffer.count();
        var matched = 0;
        if (selectedParticles.length < count) selectedParticles = new int[Math.max(count, selectedParticles.length * 2)];
        for (var i = 0; i < count; i++) {
            if (!spec.matchesLayer(buffer.layer(i))) continue;
            if (spec.shouldCullAlpha(buffer.alpha(i))) { zeroAlphaSkipped++; continue; }
            if (particleVisible(buffer, i, camera, transform, spec)) selectedParticles[matched++] = i;
        }
        if (matched == 0) return;

        boolean materialSurface = spec.geometry() == RenderSpec.Geometry.MATERIAL_SURFACE;
        var bytes = (long) (materialSurface ? MATERIAL_INSTANCE_STRIDE : INSTANCE_STRIDE) * matched;
        if (instanceBuffer == null || bytes > instanceBuffer.size()) {
            growInstances(matched);
        }
        if (instanceData == null || instanceData.capacity() < bytes) {
            instanceData = BufferUtils.createByteBuffer(Math.toIntExact(Objects.requireNonNull(instanceBuffer).size()));
        }
        var camPos = camera.position();
        var identity = transform.isIdentity();
        instanceData.clear();
        for (var selected = 0; selected < matched; selected++) {
            writeInstance(buffer, selectedParticles[selected], camPos, identity, transform, instanceData);
            if (materialSurface) {
                writeSurfaceNormal(buffer, selectedParticles[selected], identity, transform, instanceData);
                writeSurfaceClip(buffer, selectedParticles[selected], transform, camPos, instanceData);
            }
        }
        instanceData.flip();
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(instanceBuffer.slice(0, bytes), instanceData);
        uploadedInstanceBytes += bytes;

        var depthView = !transform.ignoreSceneDepth() && sceneDepthUsable(spec, IrisIntegration.isShaderPackInUse())
                && sceneDepth.view() != null ? sceneDepth.view() : farView;
        var billboard = spec.geometry() == RenderSpec.Geometry.QUAD || materialSurface;
        var pipeline = descriptorFor(spec, transform.ignoreSceneDepth());
        if (!materialSurface) {
            drawInstancedPass(pass, pipeline, shapeBuffer, cameraUbo.slice(),
                    instanceBuffer.slice(0, bytes), matched, billboard, depthView, spec);
        } else {
            // Preserve the original translucent instance order. Maintained arrays normally share
            // one tier and one draw; mixed emitter tiers use contiguous slices rather than sorting.
            for (int start = 0; start < matched; ) {
                int detail = buffer.surfaceDetail(selectedParticles[start]);
                int end = start + 1;
                while (end < matched && buffer.surfaceDetail(selectedParticles[end]) == detail) end++;
                drawInstancedPass(pass, pipeline, materialGridBuffers[detail], cameraUbo.slice(),
                        instanceBuffer.slice((long) start * MATERIAL_INSTANCE_STRIDE, (long) (end - start) * MATERIAL_INSTANCE_STRIDE),
                        end - start, true, depthView, spec);
                start = end;
            }
        }
    }

    private void drawInstancedPass(
            RenderPass pass, RenderPipeline pipeline, GpuBuffer shapeBuffer,
            GpuBufferSlice cameraSlice, GpuBufferSlice instanceSlice, int count,
            boolean billboard, GpuTextureView depthView, RenderSpec spec
    ) {
        pass.setPipeline(pipeline);
        pass.setUniform("GraphCamera", cameraSlice);
        if (billboard) {
            var textureId = spec.texture();
            if (textureId == null) {
                pass.bindTexture("Sampler0", noiseView, noiseSampler);
            } else if (textureLoader != null) {
                pass.bindTexture("Sampler0", loadedTextures.computeIfAbsent(textureId, textureLoader),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            } else {
                var texture = Minecraft.getInstance().getTextureManager().getTexture(textureId);
                pass.bindTexture("Sampler0", texture.getTextureView(), texture.getSampler());
            }
            pass.bindTexture("Sampler1", depthView, depthSampler);
        }
        pass.setVertexBuffer(0, shapeBuffer.slice());
        pass.setVertexBuffer(1, instanceSlice);
        var mesh = shapeMesh(shapeBuffer.size());
        mesh.draw(pass, count);
        instancedDrawCalls++;
        drawnInstances += count;
        if (spec.geometry() == RenderSpec.Geometry.MATERIAL_SURFACE) materialTriangles += (long) mesh.indices() / 3 * count;
    }

    private boolean particleVisible(ParticleBuffer buffer, int i, GraphCamera camera,
                                    WorldTransform transform, RenderSpec spec) {
        if (!(spec.particleBoundsScale() > 0f) || spec.geometry() != RenderSpec.Geometry.QUAD) return true;
        transform.apply(buffer.positionX(i), buffer.positionY(i), buffer.positionZ(i), worldScratch);
        float radius = Math.abs(buffer.size(i)) * spec.particleBoundsScale()
                * Math.max(1f, Math.abs(transform.scale())) + 0.25f;
        var c = camera.position();
        return particleFrustum.testSphere(worldScratch[0] - c.x, worldScratch[1] - c.y,
                worldScratch[2] - c.z, radius);
    }

    private void writeInstance(ParticleBuffer buffer, int i, Vector3f camPos, boolean identity, WorldTransform transform, ByteBuffer out) {
        var px = buffer.positionX(i);
        var py = buffer.positionY(i);
        var pz = buffer.positionZ(i);
        if (!identity) {
            transform.apply(px, py, pz, worldScratch);
            px = worldScratch[0];
            py = worldScratch[1];
            pz = worldScratch[2];
        }
        out.putFloat(px - camPos.x);
        out.putFloat(py - camPos.y);
        out.putFloat(pz - camPos.z);
        var vx = buffer.velocityX(i);
        var vy = buffer.velocityY(i);
        var vz = buffer.velocityZ(i);
        if (!identity) {
            transform.applyDirection(vx, vy, vz, worldScratch);
            vx = worldScratch[0];
            vy = worldScratch[1];
            vz = worldScratch[2];
        }
        out.putFloat(vx);
        out.putFloat(vy);
        out.putFloat(vz);
        // WorldTransform.scale must also resize billboards; position/velocity alone leave
        // radius-0 emitters (demo_fire) visually unchanged when callers setScale(...).
        out.putFloat(buffer.size(i) * transform.scale());
        out.putFloat(buffer.colorR(i));
        out.putFloat(buffer.colorG(i));
        out.putFloat(buffer.colorB(i));
        out.putFloat(buffer.alpha(i));
        out.putFloat(buffer.rotation(i));
        out.putFloat(buffer.seed(i));
        var life = buffer.lifetime(i);
        out.putFloat(life > 0f ? Math.min(1f, buffer.age(i) / life) : 0f);
    }

    private void writeSurfaceNormal(ParticleBuffer buffer, int i, boolean identity, WorldTransform transform, ByteBuffer out) {
        float x = buffer.surfaceNormalX(i), y = buffer.surfaceNormalY(i), z = buffer.surfaceNormalZ(i);
        if (!identity) {
            transform.applyDirection(x, y, z, worldScratch);
            x = worldScratch[0]; y = worldScratch[1]; z = worldScratch[2];
        }
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        if (length > 0.000001f) out.putFloat(x / length).putFloat(y / length).putFloat(z / length);
        else out.putFloat(0).putFloat(0).putFloat(1);
    }

    private void writeSurfaceClip(ParticleBuffer buffer, int i, WorldTransform transform, Vector3f camera, ByteBuffer out) {
        transform.applyClipPlane(buffer.surfaceClipX(i), buffer.surfaceClipY(i), buffer.surfaceClipZ(i),
                buffer.surfaceClipW(i), camera, clipScratch);
        out.putFloat(clipScratch[0]).putFloat(clipScratch[1]).putFloat(clipScratch[2]).putFloat(clipScratch[3]);
        out.putFloat(buffer.surfacePenetration(i));
    }

    static SequentialMesh shapeMesh(long bytes) {
        var mesh = new SequentialMesh(PrimitiveTopology.QUADS, POSITION_FORMAT,
                Math.toIntExact(bytes / POSITION_FORMAT.getVertexSize()));
        mesh.validate(bytes);
        return mesh;
    }

    private void drawTrail(
            RenderPass pass, ParticleBuffer buffer, GraphCamera camera, RenderSpec spec, WorldTransform transform
    ) {
        var mesh = trailMesh(buffer, spec);
        if (mesh.vertices() == 0) return;
        int bytes = mesh.bytes();
        if (lineBuffer == null || bytes > lineBuffer.size()) {
            growLine(mesh.vertices());
        }
        if (lineData == null || lineData.capacity() < bytes) {
            lineData = BufferUtils.createByteBuffer(Math.toIntExact(Objects.requireNonNull(lineBuffer).size()));
        }
        lineData.clear();
        writeTrail(buffer, camera, lineData, transform, spec);
        mesh.validate(lineData.position());
        lineData.flip();
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(lineBuffer.slice(0, bytes), lineData);
        pass.setPipeline(descriptorFor(spec, transform.ignoreSceneDepth()));
        pass.setUniform("GraphCamera", cameraUbo.slice());
        pass.setVertexBuffer(0, lineBuffer.slice(0, bytes));
        pass.setVertexBuffer(1, null);
        mesh.draw(pass, 1);
    }

    static SequentialMesh trailMesh(ParticleBuffer buffer, RenderSpec spec) {
        int perSegment = switch (spec.geometry()) {
            case LINE -> 2;
            case RIBBON -> 4;
            default -> throw new IllegalArgumentException("Not a trail " + spec.geometry());
        };
        var total = 0;
        for (var i = 0; i < buffer.count(); i++) {
            if (!spec.matchesLayer(buffer.layer(i))) continue;
            var size = buffer.trailSize(i);
            if (size >= 2) total += (size - 1) * perSegment;
        }
        return new SequentialMesh(topology(spec.geometry()), SIMPLE_FORMAT, total);
    }

    static void writeTrail(ParticleBuffer buffer, GraphCamera camera, ByteBuffer out,
                           WorldTransform transform, RenderSpec spec) {
        var a = new Vector3f();
        var b = new Vector3f();
        var offset = new Vector3f();
        var view = camera.viewRotation();
        var forward = new Vector3f(view.m02(), view.m12(), view.m22());
        var scratch = new float[3];
        for (int i = 0; i < buffer.count(); i++) {
            if (!spec.matchesLayer(buffer.layer(i))) continue;
            int size = buffer.trailSize(i);
            float half = Math.abs(buffer.size(i) * transform.scale()) * 0.5f;
            for (int k = 0; k < size; k++) {
                transform.apply(buffer.trailX(i, k), buffer.trailY(i, k), buffer.trailZ(i, k), scratch);
                b.set(scratch).sub(camera.position());
                if (k > 0) {
                    if (spec.geometry() == RenderSpec.Geometry.LINE) {
                        trailVertex(out, buffer, i, a, offset, 0);
                        trailVertex(out, buffer, i, b, offset, 0);
                    } else {
                        offset.set(b).sub(a).cross(forward);
                        if (offset.lengthSquared() < 1e-12f) offset.set(view.m00(), view.m10(), view.m20());
                        offset.normalize(half);
                        trailVertex(out, buffer, i, a, offset, -1);
                        trailVertex(out, buffer, i, a, offset, 1);
                        trailVertex(out, buffer, i, b, offset, 1);
                        trailVertex(out, buffer, i, b, offset, -1);
                    }
                }
                a.set(b);
            }
        }
    }

    private static void trailVertex(ByteBuffer out, ParticleBuffer buffer, int i, Vector3f point,
                                    Vector3f offset, int side) {
        putVertex(out, point.x + side * offset.x, point.y + side * offset.y, point.z + side * offset.z,
                buffer.colorR(i), buffer.colorG(i), buffer.colorB(i), buffer.alpha(i));
    }

    private static void putVertex(ByteBuffer out, float x, float y, float z, float r, float g, float b, float a) {
        out.putFloat(x).putFloat(y).putFloat(z);
        out.putFloat(r).putFloat(g).putFloat(b).putFloat(a);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        var failures = new VfxCleanup();
        if (curveStripVertexBuffer != null) failures.attempt(curveStripVertexBuffer::close);
        if (surfaceBuffer != null) failures.attempt(surfaceBuffer::close);
        if (arcIndexStaging != null) failures.attempt(() -> MemoryUtil.memFree(arcIndexStaging));
        if (arcVertexStaging != null) failures.attempt(() -> MemoryUtil.memFree(arcVertexStaging));
        if (arcTubeIndexBuffer != null) failures.attempt(arcTubeIndexBuffer::close);
        if (arcTubeVertexBuffer != null) failures.attempt(arcTubeVertexBuffer::close);
        if (lineBuffer != null) failures.attempt(lineBuffer::close);
        if (instanceBuffer != null) failures.attempt(instanceBuffer::close);
        failures.attempt(sceneDepth::close);
        failures.attempt(resources::close);
        loadedTextures.clear();
        arcVertexStaging = null;
        arcIndexStaging = null;
        arcBuffer = null;
        curveStripBuffer = null;
        curveStripData = null;
        instanceData = null;
        lineData = null;
        surfaceData = null;
        failures.finish();
    }

    private void writeCamera(GpuDevice device, GraphCamera camera) {
        try (var stack = MemoryStack.stackPush()) {
            var builder = Std140Builder.onStack(stack, CAMERA_UBO_SIZE);
            builder.putMat4f(camera.viewRotation());
            builder.putMat4f(camera.projection());
            device.createCommandEncoder().writeToBuffer(cameraUbo.slice(), builder.get());
        }
    }

    static boolean sceneDepthUsable(RenderSpec.Geometry geometry) {
        return sceneDepthUsable(geometry, IrisIntegration.isShaderPackInUse());
    }

    /** Solid surface outputs still depth-test, but do not need a soft-particle texture copy. */
    static boolean sceneDepthUsable(RenderSpec spec, boolean shaderPackInUse) {
        return spec.softDepth() && sceneDepthUsable(spec.geometry(), shaderPackInUse);
    }

    static boolean sceneDepthUsable(
            RenderSpec.Geometry geometry,
            boolean shaderPackInUse
    ) {
        return (geometry == RenderSpec.Geometry.QUAD || geometry == RenderSpec.Geometry.MATERIAL_SURFACE) && !shaderPackInUse;
    }

    private static void clearTarget(GpuDevice device, GpuTextureView target, @Nullable GpuTextureView depth) {
        var encoder = device.createCommandEncoder();
        try (var _ = encoder.createRenderPass(() -> "VfxGraph Clear", target, Optional.of(CLEAR_COLOR), depth, OptionalDouble.of(0.0))) {
        }
    }

    private void growInstances(int requiredInstances) {
        var newCapacity = Math.max(requiredInstances, instanceCapacity * 2);
        var old = instanceBuffer;
        instanceBuffer = RenderSystem.getDevice().createBuffer(
                () -> "VfxGraph Instances",
                GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                (long) MATERIAL_INSTANCE_STRIDE * newCapacity);
        instanceCapacity = newCapacity;
        if (old != null) old.close();
    }

    private void growLine(int requiredVertices) {
        var newCapacity = Math.max(requiredVertices, lineCapacity * 2);
        var old = lineBuffer;
        lineBuffer = RenderSystem.getDevice().createBuffer(
                () -> "VfxGraph Line",
                GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                (long) SIMPLE_FORMAT.getVertexSize() * newCapacity);
        lineCapacity = newCapacity;
        if (old != null) old.close();
    }

    private void drawSurfaces(RenderPass pass, List<SurfaceMesh> surfaces, GraphCamera camera) {
        var totalVerts = 0;
        for (var sm : surfaces) {
            totalVerts += sm.triangles().length / 3;
        }
        if (totalVerts == 0) return;

        var bytes = (long) SIMPLE_FORMAT.getVertexSize() * totalVerts;
        if (surfaceBuffer == null || bytes > surfaceBuffer.size()) {
            growSurface(totalVerts);
        }
        if (surfaceData == null || surfaceData.capacity() < bytes) {
            surfaceData = BufferUtils.createByteBuffer(Math.toIntExact(bytes));
        }
        var camPos = camera.position();
        surfaceData.clear();
        for (var sm : surfaces) {
            var tris = sm.triangles();
            for (var i = 0; i + 2 < tris.length; i += 3) {
                putVertex(surfaceData, tris[i] - camPos.x, tris[i + 1] - camPos.y, tris[i + 2] - camPos.z,
                        sm.r(), sm.g(), sm.b(), sm.a());
            }
        }
        surfaceData.flip();
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(surfaceBuffer.slice(0, bytes), surfaceData);

        pass.setPipeline(surfacePipeline());
        pass.setUniform("GraphCamera", cameraUbo.slice());
        pass.setVertexBuffer(0, surfaceBuffer.slice(0, bytes));
        pass.setVertexBuffer(1, null);
        var sequential = RenderSystem.getSequentialBuffer(PrimitiveTopology.TRIANGLES);
        var indices = sequential.getBuffer(totalVerts);
        pass.setIndexBuffer(indices, sequential.type());
        pass.drawIndexed(totalVerts, 1, 0, 0, 0);
    }

    private void growSurface(int requiredVertices) {
        var newCapacity = Math.max(requiredVertices, surfaceCapacity * 2);
        var old = surfaceBuffer;
        surfaceBuffer = RenderSystem.getDevice().createBuffer(
                () -> "VfxGraph Surface",
                GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                (long) SIMPLE_FORMAT.getVertexSize() * newCapacity);
        surfaceCapacity = newCapacity;
        if (old != null) old.close();
    }

    private static ByteBuffer buildNoiseTile() {
        var rng = new Random(0xC0FFEEL);
        var grid = new float[NOISE_SIZE + 1][NOISE_SIZE + 1];
        for (var row : grid) {
            for (var x = 0; x <= NOISE_SIZE; x++) {
                row[x] = rng.nextFloat();
            }
        }
        var data = new float[NOISE_SIZE * NOISE_SIZE];
        var min = Float.MAX_VALUE;
        var max = -Float.MAX_VALUE;
        for (var y = 0; y < NOISE_SIZE; y++) {
            for (var x = 0; x < NOISE_SIZE; x++) {
                var sum = 0f;
                var amp = 0.5f;
                for (var o = 0; o < 3; o++) {
                    var freq = (float) (1 << o);
                    sum += amp * valueNoise(x * freq, y * freq, grid);
                    amp *= 0.5f;
                }
                data[y * NOISE_SIZE + x] = sum;
                min = Math.min(min, sum);
                max = Math.max(max, sum);
            }
        }
        var out = BufferUtils.createByteBuffer(NOISE_SIZE * NOISE_SIZE * 4);
        var range = Math.max(max - min, 1e-6f);
        for (var value : data) {
            var b = (int) ((value - min) / range * 255f);
            var channel = (byte) b;
            out.put(channel).put(channel).put(channel).put((byte) 255);
        }
        out.flip();
        return out;
    }

    private static float valueNoise(float x, float y, float[][] grid) {
        var xi = Math.floorMod((int) Math.floor(x), NOISE_SIZE);
        var yi = Math.floorMod((int) Math.floor(y), NOISE_SIZE);
        var xf = x - (float) Math.floor(x);
        var yf = y - (float) Math.floor(y);
        var x1 = (xi + 1) % NOISE_SIZE;
        var y1 = (yi + 1) % NOISE_SIZE;
        var a = grid[yi][xi];
        var b = grid[yi][x1];
        var c = grid[y1][xi];
        var d = grid[y1][x1];
        var u = xf * xf * (3f - 2f * xf);
        var v = yf * yf * (3f - 2f * yf);
        return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v;
    }

    private static ByteBuffer buildQuad() {
        var format = VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT).build();
        try (var byteBufferBuilder = ByteBufferBuilder.exactlySized(format.getVertexSize() * 4)) {
            var builder = new BufferBuilder(byteBufferBuilder, PrimitiveTopology.QUADS, format);
            builder.addVertex(0.0f, 0.0f, 0.0f);
            builder.addVertex(1.0f, 0.0f, 0.0f);
            builder.addVertex(1.0f, 1.0f, 0.0f);
            builder.addVertex(0.0f, 1.0f, 0.0f);
            try (var meshData = builder.buildOrThrow()) {
                var source = meshData.vertexBuffer();
                return BufferUtils.createByteBuffer(source.remaining()).put(source).flip();
            }
        }
    }

    /** Tessellated UV domain for skeletal feathers and continuous curved material fans. */
    private static ByteBuffer buildMaterialGrid(int columns, int rows) {
        // Own these bytes until device.createBuffer consumes them; a MeshData view cannot
        // escape a closed ByteBufferBuilder, whose native allocation has already been freed.
        var bytes = BufferUtils.createByteBuffer(POSITION_FORMAT.getVertexSize() * columns * rows * 4);
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < columns; x++) {
                float left = x / (float) columns, right = (x + 1) / (float) columns;
                float bottom = y / (float) rows, top = (y + 1) / (float) rows;
                bytes.putFloat(left).putFloat(bottom).putFloat(0);
                bytes.putFloat(right).putFloat(bottom).putFloat(0);
                bytes.putFloat(right).putFloat(top).putFloat(0);
                bytes.putFloat(left).putFloat(top).putFloat(0);
            }
        }
        return bytes.flip();
    }

    private static ByteBuffer buildCube() {
        var format = VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT).build();
        try (var byteBufferBuilder = ByteBufferBuilder.exactlySized(format.getVertexSize() * 24)) {
            var builder = new BufferBuilder(byteBufferBuilder, PrimitiveTopology.QUADS, format);
            builder.addVertex(1, 0, 0).addVertex(1, 1, 0).addVertex(1, 1, 1).addVertex(1, 0, 1);
            builder.addVertex(0, 0, 1).addVertex(0, 1, 1).addVertex(0, 1, 0).addVertex(0, 0, 0);
            builder.addVertex(0, 1, 0).addVertex(1, 1, 0).addVertex(1, 1, 1).addVertex(0, 1, 1);
            builder.addVertex(0, 0, 1).addVertex(1, 0, 1).addVertex(1, 0, 0).addVertex(0, 0, 0);
            builder.addVertex(0, 0, 1).addVertex(1, 0, 1).addVertex(1, 1, 1).addVertex(0, 1, 1);
            builder.addVertex(1, 0, 0).addVertex(0, 0, 0).addVertex(0, 1, 0).addVertex(1, 1, 0);
            try (var meshData = builder.buildOrThrow()) {
                var source = meshData.vertexBuffer();
                return BufferUtils.createByteBuffer(source.remaining()).put(source).flip();
            }
        }
    }
}
