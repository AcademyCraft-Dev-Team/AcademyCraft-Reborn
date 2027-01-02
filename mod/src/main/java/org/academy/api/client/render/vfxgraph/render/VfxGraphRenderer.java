package org.academy.api.client.render.vfxgraph.render;

import com.google.common.collect.MapMaker;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.resources.Identifier;
import org.academy.api.client.compatibility.IrisIntegration;
import org.academy.api.client.gui.environment.ResolvedTexture;
import org.academy.api.client.gui.environment.UiEnvironment;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.post.PostEffect;
import org.academy.api.client.render.vfxgraph.block.BlockGeometryBuffer;
import org.academy.api.client.render.vfxgraph.curve.CurveBuffer;
import org.academy.api.client.render.vfxgraph.curve.CurveToMeshBuilder;
import org.academy.api.client.render.vfxgraph.instance.InstanceGeometryBuffer;
import org.academy.api.client.render.vfxgraph.runtime.VfxCleanup;
import org.academy.api.client.render.vfxgraph.shape.SurfaceDetailSelector;
import org.academy.api.client.render.vfxgraph.sim.CurveStripBuffer;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.academy.api.client.resources.R;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class VfxGraphRenderer {
    private static final int INSTANCE_STRIDE = (3 + 3 + 1 + 4 + 1 + 1 + 1) * 4;
    private static final int CAMERA_UBO_SIZE = 2 * 64;
    private static final int NOISE_SIZE = 256;
    private static final int ARC_LIGHTNING_UBO_SIZE = 16;
    private static final int DISTORTION_UBO_SIZE = 16;
    private static final VertexFormat DISTORTION_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .build();

    private static final VertexFormat INSTANCE_FORMAT = VertexFormat.builder(1)
            .addAttribute("InstancePos", GpuFormat.RGB32_FLOAT)
            .addAttribute("InstanceVel", GpuFormat.RGB32_FLOAT)
            .addAttribute("InstanceSize", GpuFormat.R32_FLOAT)
            .addAttribute("InstanceColor", GpuFormat.RGBA32_FLOAT)
            .addAttribute("InstanceRot", GpuFormat.R32_FLOAT)
            .addAttribute("InstanceSeed", GpuFormat.R32_FLOAT)
            .addAttribute("InstanceAge", GpuFormat.R32_FLOAT)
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
    private static final VertexFormat POSITION_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .build();
    private static final VertexFormat SIMPLE_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA32_FLOAT)
            .build();
    private static final VertexFormat SCREEN_FLASH_INSTANCE_FORMAT = VertexFormat.builder(1)
            .addAttribute("InstanceColor", GpuFormat.RGBA32_FLOAT)
            .build();
    private static final VertexFormat TEX_VERTEX_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .build();
    private static final VertexFormat INSTANCE_MAT_FORMAT = VertexFormat.builder(1)
            .addAttribute("InstanceMat", GpuFormat.RGBA32_FLOAT, 4)
            .build();
    private static final VertexFormat BLOCK_MESH_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA32_FLOAT)
            .addAttribute("UV2", DefaultVertexFormat.UV2_FORMAT)
            .build();
    private static final BindGroupLayout BLOCK_BIND_GROUP = BindGroupLayout.builder()
            .withUniform("GraphCamera", UniformType.UNIFORM_BUFFER)
            .withUniform("Sampler0", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("Sampler2", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("Fog", UniformType.UNIFORM_BUFFER)
            .build();
    private static final int INSTANCED_PARAMS_SIZE = 32;
    private static final BindGroupLayout CAMERA_BIND_GROUP = BindGroupLayout.builder()
            .withUniform("GraphCamera", UniformType.UNIFORM_BUFFER)
            .build();
    private static final BindGroupLayout ARC_BIND_GROUP = BindGroupLayout.builder()
            .withUniform("GraphCamera", UniformType.UNIFORM_BUFFER)
            .withUniform("ArcLightning", UniformType.UNIFORM_BUFFER)
            .build();
    private static final BindGroupLayout TEX_BIND_GROUP = BindGroupLayout.builder()
            .withUniform("GraphCamera", UniformType.UNIFORM_BUFFER)
            .withUniform("Sampler0", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("Sampler1", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("Globals", UniformType.UNIFORM_BUFFER)
            .withUniform("InstancedParams", UniformType.UNIFORM_BUFFER)
            .build();
    private static final BindGroupLayout NOISE_BIND_GROUP = BindGroupLayout.builder()
            .withUniform("GraphCamera", UniformType.UNIFORM_BUFFER)
            .withUniform("Sampler0", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("Sampler1", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();
    private static final Vector4f CLEAR_COLOR = new Vector4f(0.07f, 0.08f, 0.1f, 1f);
    private static final VertexFormat ARC_TUBE_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Normal", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA32_FLOAT)
            .build();
    private static final Map<PipelineKey, RenderPipeline> DESCRIPTORS = new MapMaker().weakValues().makeMap();
    private static final VertexFormat STRIP_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA32_FLOAT)
            .build();
    private final float[] worldScratch = new float[3];
    private final float[] clipScratch = new float[4];
    private final GpuBuffer[] materialGrids = new GpuBuffer[SurfaceDetailSelector.FAR + 1];
    private final FrustumIntersection particleFrustum = new FrustumIntersection();
    private final Matrix4f particleProjection = new Matrix4f();
    private final Matrix4f lastView = new Matrix4f();
    private final Matrix4f lastProjection = new Matrix4f();
    private final Map<ArcKey, ArcMesh> glowMeshes = new HashMap<>();
    private final GpuBuffer quadBuffer;
    private final GpuBuffer cubeBuffer;
    private final GpuTexture noiseTexture;
    private final GpuTextureView noiseView;
    private final GpuSampler noiseSampler;
    private final SceneDepth sceneDepth = new SceneDepth();
    private final GpuTexture farTexture;
    private final GpuTextureView farView;
    private final GpuSampler depthSampler;
    private final GpuSampler distortionSampler;
    private final VfxResources resources = new VfxResources();
    private int[] selectedParticles = new int[4096];
    private @Nullable Batch batch;
    private int cameraUploads;
    private boolean reuseWithinFrame;
    private boolean closed;
    private int depthCopies;
    private int arcBuilds;
    private int arcReuses;
    private long arcBytes;
    private @Nullable CurveBuffer arcBuffer;
    private @Nullable InstanceGeometryBuffer instanceGeometry;
    private @Nullable BlockGeometryBuffer blockGeometry;
    public VfxGraphRenderer() {
        var device = RenderSystem.getDevice();

        try {
            quadBuffer = resources.own(device.createBuffer(() -> "VfxGraph Quad", GpuBuffer.USAGE_VERTEX, buildQuad()));
            for (int detail = 0; detail < materialGrids.length; detail++) {
                int level = detail;
                materialGrids[detail] = resources.own(device.createBuffer(() -> "VfxGraph Material Grid " + level,
                        GpuBuffer.USAGE_VERTEX, buildMaterialGrid(SurfaceDetailSelector.gridX(detail),
                                SurfaceDetailSelector.gridY(detail))));
            }
            cubeBuffer = resources.own(device.createBuffer(() -> "VfxGraph Cube", GpuBuffer.USAGE_VERTEX, buildCube()));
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
            distortionSampler = resources.own(device.createSampler(
                    AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.empty()));
        } catch (RuntimeException | Error failure) {
            try {
                resources.close();
            } catch (RuntimeException | Error cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    static BlendFunction blendFor(RenderSpec spec) {
        if (spec.blend() == RenderSpec.Blend.TRANSLUCENT) return BlendFunction.TRANSLUCENT;
        return spec.geometry() == RenderSpec.Geometry.CURVE_STRIP ? BlendFunction.LIGHTNING : BlendFunction.ADDITIVE;
    }

    static RenderPipeline arcTubePipeline(RenderSpec spec, boolean bloomPass) {
        var blend = bloomPass ? BlendFunction.ADDITIVE : BlendFunction.TRANSLUCENT;
        var key = PipelineKey.fixed(bloomPass ? Pass.BLOOM : Pass.ARC, spec, blend);
        return DESCRIPTORS.computeIfAbsent(key, _ -> {
            var name = "vfx_graph_arc_tube_" + (bloomPass ? "bloom_" : "main_")
                    + spec.vertexShader().getPath() + "_" + spec.fragmentShader().getPath();
            return buildPipeline(name, spec.vertexShader(), spec.fragmentShader(), ARC_BIND_GROUP, ARC_TUBE_FORMAT,
                    null, blend, PrimitiveTopology.TRIANGLES, false);
        });
    }

    static RenderPipeline descriptorFor(RenderSpec s, boolean ignoreDepthTest) {
        var key = new PipelineKey(ignoreDepthTest ? Pass.NO_DEPTH : Pass.NORMAL, s.vertexShader(), s.fragmentShader(),
                s.geometry(), blendFor(s), s.topology(), null);
        return DESCRIPTORS.computeIfAbsent(key, _ -> {
            var bindGroup = switch (s.geometry()) {
                case QUAD, MATERIAL_SURFACE -> NOISE_BIND_GROUP;
                case ARC -> ARC_BIND_GROUP;
                case INSTANCED_TEX -> TEX_BIND_GROUP;
                default -> CAMERA_BIND_GROUP;
            };
            var vertexFormat = switch (s.geometry()) {
                case LINE, RIBBON -> SIMPLE_FORMAT;
                case ARC -> ARC_TUBE_FORMAT;
                case INSTANCED_TEX -> TEX_VERTEX_FORMAT;
                case CURVE_STRIP -> STRIP_FORMAT;
                default -> POSITION_FORMAT;
            };
            var instanceFormat = switch (s.geometry()) {
                case LINE, RIBBON, ARC, CURVE_STRIP -> null;
                case INSTANCED_TEX -> INSTANCE_MAT_FORMAT;
                case MATERIAL_SURFACE -> MATERIAL_INSTANCE_FORMAT;
                default -> INSTANCE_FORMAT;
            };
            var topology = s.topology();
            var locationName = "vfx_graph_" + (ignoreDepthTest ? "nodepth_" : "")
                    + s.geometry().name().toLowerCase(Locale.ROOT)
                    + "_" + s.blend().name().toLowerCase(Locale.ROOT)
                    + "_" + s.vertexShader().getPath() + "_" + s.fragmentShader().getPath()
                    + (s.geometry() == RenderSpec.Geometry.INSTANCED_TEX && topology == PrimitiveTopology.TRIANGLES
                    ? "_tri" : "");
            return buildPipeline(locationName, s.vertexShader(), s.fragmentShader(),
                    bindGroup, vertexFormat, instanceFormat, blendFor(s), topology, ignoreDepthTest);
        });
    }

    private static GpuBufferSlice writeArcLightning(float emission, boolean bloomPass) {
        try (var mapped = mapUniform(ARC_LIGHTNING_UBO_SIZE)) {
            mapped.data().putFloat(0f).putFloat(bloomPass ? 1f : 0f).putFloat(emission).putFloat(0f);
            return mapped.slice();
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
                .withColorTargetState(new ColorTargetState(blend))
                .withPrimitiveTopology(topology)
                .withVertexBinding(0, vertexFormat);
        if (!ignoreDepthTest)
            builder.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false));
        if (instanceFormat != null) {
            builder.withVertexBinding(1, instanceFormat);
        }
        return builder.build();
    }

    static SequentialMesh distortionMesh(int rings) {
        return new SequentialMesh(PrimitiveTopology.QUADS, DISTORTION_FORMAT, Math.multiplyExact(rings, 4));
    }

    private static void putDistortionVertex(ByteBuffer out, float x, float y, float z, float u, float v) {
        out.putFloat(x).putFloat(y).putFloat(z).putFloat(u).putFloat(v);
    }

    static RenderPipeline distortionPipeline(RenderSpec s) {
        return DESCRIPTORS.computeIfAbsent(PipelineKey.fixed(Pass.DISTORTION, s, BlendFunction.TRANSLUCENT), _ -> {
            var bindGroup = BindGroupLayout.builder()
                    .withUniform("GraphCamera", UniformType.UNIFORM_BUFFER)
                    .withUniform("DistortionRing", UniformType.UNIFORM_BUFFER)
                    .withUniform("Sampler0", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("Globals", UniformType.UNIFORM_BUFFER)
                    .build();
            var pipeline = RenderPipeline.builder()
                    .withLocation(Identifier.fromNamespaceAndPath("academy", "pipeline/vfx_graph_distortion_ring"))
                    .withVertexShader(s.vertexShader())
                    .withFragmentShader(s.fragmentShader())
                    .withBindGroupLayout(bindGroup)
                    .withCull(false)
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                    .withPrimitiveTopology(PrimitiveTopology.QUADS)
                    .withVertexBinding(0, DISTORTION_FORMAT)
                    .build();
            return pipeline;
        });
    }

    static RenderPipeline screenFlashPipeline(RenderSpec s) {
        var blend = s.blend() == RenderSpec.Blend.TRANSLUCENT ? BlendFunction.TRANSLUCENT : BlendFunction.ADDITIVE;
        return DESCRIPTORS.computeIfAbsent(PipelineKey.fixed(Pass.FLASH, s, blend), _ -> {
            var pipeline = RenderPipeline.builder()
                    .withLocation(Identifier.fromNamespaceAndPath("academy", "pipeline/vfx_graph_screen_flash"))
                    .withVertexShader(s.vertexShader())
                    .withFragmentShader(s.fragmentShader())
                    .withCull(false)
                    .withColorTargetState(new ColorTargetState(blend))
                    .withPrimitiveTopology(PrimitiveTopology.QUADS)
                    .withVertexBinding(0, POSITION_FORMAT)
                    .withVertexBinding(1, SCREEN_FLASH_INSTANCE_FORMAT)
                    .build();
            return pipeline;
        });
    }

    static List<ArcOutput> arcOutputs(CurveBuffer arcs, List<RenderSpec> specs, boolean bloomPass) {
        var outputs = new ArrayList<ArcOutput>();
        for (var index = 0; index < specs.size(); index++) {
            var spec = specs.get(index);
            if (spec.geometry() != RenderSpec.Geometry.ARC) continue;
            if (bloomPass ? !spec.feedsBloom() : spec.bloomOnly()) continue;
            var segments = Math.clamp(spec.arc().segments(), 3, 16);
            int vertices = 0, indices = 0;
            for (var a = 0; a < arcs.count(); a++) {
                var arc = arcs.arc(a);
                if (!spec.matchesArcLayer(arc.layer())) continue;
                var size = CurveToMeshBuilder.measure(arc, segments);
                vertices += size.vertices();
                indices += size.indices();
            }
            if (indices > 0) outputs.add(new ArcOutput(index, outputs.size(), spec, vertices, indices));
        }
        return outputs;
    }

    static void writeArcMesh(CurveBuffer arcs, RenderSpec spec, Vector3f camera, WorldTransform transform,
                             ByteBuffer vertices, ByteBuffer indices) {
        var style = spec.arc();
        var segments = Math.clamp(style.segments(), 3, 16);
        var writer = new ArcVertexWriter(camera, transform, style.overallScale());
        int baseVertex = 0;
        for (int i = 0; i < arcs.count(); i++) {
            var arc = arcs.arc(i);
            if (!spec.matchesArcLayer(arc.layer())) continue;
            var light = CurveLightings.get().light(arc);
            baseVertex += CurveToMeshBuilder.append(arc, segments,
                    arc.r() * light.intensity(), arc.g() * light.intensity(), arc.b() * light.intensity(), arc.a() * light.alpha(),
                    style.branchBrightnessScale(), vertices, indices, baseVertex, writer);
        }
    }

    private static GpuBufferSlice writeInstancedParams(RenderSpec spec) {
        try (var mapped = mapUniform(INSTANCED_PARAMS_SIZE)) {
            var out = mapped.data();
            var scale = spec.scale();
            out.putFloat(scale.x()).putFloat(scale.y()).putFloat(scale.z()).putFloat(1f);
            var color = spec.color();
            out.putFloat(color.r()).putFloat(color.g()).putFloat(color.b()).putFloat(color.a());
            return mapped.slice();
        }
    }

    static void compactBlockMeshVertices(BlockGeometryBuffer geometry, ByteBuffer staging,
                                         Vector3f camPos) {
        staging.clear();
        var vertices = geometry.layerVertices();
        var counts = geometry.layerVertexCounts();
        if (vertices == null || counts == null) return;
        for (var layer = 0; layer < counts.length; layer++) {
            var count = counts[layer];
            if (count == 0) continue;
            var buffer = vertices[layer];
            if (buffer == null) throw new IllegalStateException("Missing vertices for nonempty layer " + layer);
            var source = buffer.duplicate().order(buffer.order());
            for (var i = 0; i < count; i++) {
                staging.putFloat(source.getFloat() - camPos.x);
                staging.putFloat(source.getFloat() - camPos.y);
                staging.putFloat(source.getFloat() - camPos.z);
                staging.putFloat(source.getFloat());
                staging.putFloat(source.getFloat());
                staging.putFloat(source.getFloat());
                staging.putFloat(source.getFloat());
                staging.putFloat(source.getFloat());
                staging.putFloat(source.getFloat());
                staging.putShort(source.getShort());
                staging.putShort(source.getShort());
                source.position(source.position() + 4 * Byte.BYTES);
            }
        }
    }

    static RenderPipeline blockMeshPipeline(RenderSpec s, ChunkSectionLayer layer) {
        var blend = s.blend() == RenderSpec.Blend.TRANSLUCENT ? BlendFunction.TRANSLUCENT : BlendFunction.ADDITIVE;
        var key = new PipelineKey(Pass.BLOCK, s.vertexShader(), s.fragmentShader(), RenderSpec.Geometry.BLOCK_QUADS,
                blend, PrimitiveTopology.QUADS, layer);
        return DESCRIPTORS.computeIfAbsent(key, _ -> {
            var shaderSuffix = (s.vertexShader().getPath() + "_" + s.fragmentShader().getPath())
                    .replace('/', '_') + "_" + layer.name().toLowerCase(Locale.ROOT);
            var additive = s.blend() != RenderSpec.Blend.TRANSLUCENT;
            var builder = RenderPipeline.builder()
                    .withLocation(Identifier.fromNamespaceAndPath("academy",
                            "pipeline/vfx_graph_block_mesh_" + shaderSuffix))
                    .withVertexShader(s.vertexShader())
                    .withFragmentShader(s.fragmentShader())
                    .withBindGroupLayout(BLOCK_BIND_GROUP)
                    .withCull(false)
                    .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
                    .withColorTargetState(additive ? new ColorTargetState(BlendFunction.ADDITIVE)
                            : layer == ChunkSectionLayer.TRANSLUCENT ? new ColorTargetState(BlendFunction.TRANSLUCENT)
                            : ColorTargetState.DEFAULT)
                    .withPrimitiveTopology(PrimitiveTopology.QUADS)
                    .withVertexBinding(0, BLOCK_MESH_FORMAT);
            if (layer == ChunkSectionLayer.CUTOUT) builder.withShaderDefine("ALPHA_CUTOUT", 0.5f);
            var pipeline = builder.build();
            return pipeline;
        });
    }

    static SequentialMesh shapeMesh(long bytes) {
        var mesh = new SequentialMesh(PrimitiveTopology.QUADS, POSITION_FORMAT,
                Math.toIntExact(bytes / POSITION_FORMAT.getVertexSize()));
        mesh.validate(bytes);
        return mesh;
    }

    private static GpuBufferSlice writeVertices(int bytes, Consumer<ByteBuffer> writer) {
        var memory = RenderSystem.getDevice().createCommandEncoder().transientMemory();
        try (var mapped = memory.allocateGpuMapped(bytes, Float.BYTES, GpuBuffer.USAGE_VERTEX)) {
            writer.accept(mapped.data());
            if (mapped.data().position() != bytes) throw new IllegalStateException("VFX vertex size mismatch");
            return mapped.slice();
        }
    }

    static SequentialMesh trailMesh(ParticleBuffer buffer, RenderSpec spec) {
        int perSegment = switch (spec.geometry()) {
            case LINE -> 2;
            case RIBBON -> 4;
            default -> throw new IllegalArgumentException("Not a trail " + spec.geometry());
        };
        var layers = spec.particleLayers();
        var total = 0;
        for (var i = 0; i < buffer.count(); i++) {
            if (!layers.matches(buffer.layer(i))) continue;
            var size = buffer.trailSize(i);
            if (size >= 2) total += (size - 1) * perSegment;
        }
        return new SequentialMesh(spec.topology(), SIMPLE_FORMAT, total);
    }

    static void writeTrail(ParticleBuffer buffer, GraphCamera camera, ByteBuffer out,
                           WorldTransform transform, RenderSpec spec) {
        var a = new Vector3f();
        var b = new Vector3f();
        var offset = new Vector3f();
        var view = camera.viewRotation();
        var forward = new Vector3f(view.m02(), view.m12(), view.m22());
        var scratch = new float[3];
        var layers = spec.particleLayers();
        for (int i = 0; i < buffer.count(); i++) {
            if (!layers.matches(buffer.layer(i))) continue;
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

    private static GpuBufferSlice.MappedView mapUniform(int bytes) {
        var device = RenderSystem.getDevice();
        var alignment = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        return device.createCommandEncoder().transientMemory().allocateGpuMapped(bytes, alignment, GpuBuffer.USAGE_UNIFORM);
    }

    static boolean sceneDepthUsable(
            RenderSpec.Geometry geometry
    ) {
        return geometry == RenderSpec.Geometry.QUAD || geometry == RenderSpec.Geometry.MATERIAL_SURFACE;
    }

    private static void clearTarget(GpuDevice device, GpuTextureView target, @Nullable GpuTextureView depth) {
        var encoder = device.createCommandEncoder();
        encoder.clearColorTexture(target.texture(), CLEAR_COLOR);
        if (depth != null) encoder.clearDepthTexture(depth.texture(), 0.0);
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
        return buildMaterialGrid(1, 1);
    }

    private static ByteBuffer buildMaterialGrid(int columns, int rows) {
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

    public void beginFrame() {
        if (batch != null) {
            batch.depthSource = null;
            batch.camera = null;
        }
        glowMeshes.clear();
        reuseWithinFrame = true;
        depthCopies = arcBuilds = arcReuses = cameraUploads = 0;
        arcBytes = 0;
    }

    public FrameWork frameWork() {
        return new FrameWork(depthCopies, arcBuilds, arcReuses, arcBytes, cameraUploads);
    }

    public void clearGeometry() {
        arcBuffer = null;
        instanceGeometry = null;
        blockGeometry = null;
    }

    public void setArcBuffer(@Nullable CurveBuffer buffer) {
        this.arcBuffer = buffer;
    }

    public void setInstanceGeometry(@Nullable InstanceGeometryBuffer buffer) {
        this.instanceGeometry = buffer;
    }

    public void setBlockGeometry(@Nullable BlockGeometryBuffer buffer) {
        this.blockGeometry = buffer;
    }

    public void renderDistortionRings(GpuTextureView target, ParticleBuffer buffer, RenderSpec spec,
                                      RenderSpec.DistortionRing ring, WorldTransform transform, GraphCamera camera) {
        var count = 0;
        var layers = spec.particleLayers();
        for (var i = 0; i < buffer.count(); i++) {
            if (layers.matches(buffer.layer(i))) count++;
        }
        if (count == 0) return;

        var scene = PostEffect.MAIN_SCENE.getColorTextureView();
        if (scene == null) return;
        var mesh = distortionMesh(count);
        var vertices = writeVertices(mesh.bytes(), out -> writeDistortionVertices(out, buffer, layers, transform, camera));
        var device = RenderSystem.getDevice();
        var cameraSlice = writeCamera(camera);
        var aspect = Math.abs(camera.projection().m11() / camera.projection().m00());
        GpuBufferSlice ringParams;
        try (var mapped = mapUniform(DISTORTION_UBO_SIZE)) {
            mapped.data().putFloat(ring.strength()).putFloat(ring.width()).putFloat(ring.edgeBlur()).putFloat(aspect);
            ringParams = mapped.slice();
        }
        var pipeline = distortionPipeline(spec);
        var encoder = device.createCommandEncoder();
        try (var pass = encoder.createRenderPass(
                () -> "VfxGraph distortion", RenderPassLayouts.COLOR_ONLY, target, Optional.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("GraphCamera", cameraSlice);
            pass.setUniform("DistortionRing", ringParams);
            pass.setUniform("Sampler0", scene, distortionSampler);
            pass.setVertexBuffer(0, vertices);
            mesh.draw(pass, 1);
        }
    }

    private void writeDistortionVertices(ByteBuffer out, ParticleBuffer buffer, RenderSpec.ParticleLayers layers,
                                         WorldTransform transform, GraphCamera camera) {
        var cam = camera.position();
        var identity = transform.isIdentity();
        for (var i = 0; i < buffer.count(); i++) {
            if (!layers.matches(buffer.layer(i))) continue;
            var px = buffer.positionX(i);
            var py = buffer.positionY(i);
            var pz = buffer.positionZ(i);
            if (!identity) {
                transform.apply(px, py, pz, worldScratch);
                px = worldScratch[0];
                py = worldScratch[1];
                pz = worldScratch[2];
            }
            var half = Math.abs(buffer.size(i) * transform.scale()) * 0.5f;
            var u = new Vector3f(1f, 0f, 0f).rotate(transform.rotation());
            var v = new Vector3f(0f, 1f, 0f).rotate(transform.rotation());
            var roll = buffer.rotation(i);
            if (roll != 0f) {
                var c = (float) Math.cos(roll);
                var s = (float) Math.sin(roll);
                var nux = u.x * c + v.x * s;
                var nuy = u.y * c + v.y * s;
                var nuz = u.z * c + v.z * s;
                v.set(v.x * c - u.x * s, v.y * c - u.y * s, v.z * c - u.z * s);
                u.set(nux, nuy, nuz);
            }
            var rx = px - cam.x;
            var ry = py - cam.y;
            var rz = pz - cam.z;
            putDistortionVertex(out, rx - u.x * half - v.x * half, ry - u.y * half - v.y * half, rz - u.z * half - v.z * half, 0f, 0f);
            putDistortionVertex(out, rx + u.x * half - v.x * half, ry + u.y * half - v.y * half, rz + u.z * half - v.z * half, 1f, 0f);
            putDistortionVertex(out, rx + u.x * half + v.x * half, ry + u.y * half + v.y * half, rz + u.z * half + v.z * half, 1f, 1f);
            putDistortionVertex(out, rx - u.x * half + v.x * half, ry - u.y * half + v.y * half, rz - u.z * half + v.z * half, 0f, 1f);
        }
    }

    public void renderScreenFlash(GpuTextureView target, List<ScreenFlashSource> sources) {
        var sum = 0f;
        var cap = 1f;
        var r = 0.80f;
        var g = 0.93f;
        var b = 1.0f;
        RenderSpec firstSpec = null;
        var any = false;
        for (var source : sources) {
            var buffer = source.buffer();
            if (buffer.count() == 0) continue;
            cap = Math.max(cap, source.cap());
            for (var spec : source.specs()) {
                if (spec.geometry() != RenderSpec.Geometry.SCREEN_FLASH) continue;
                if (firstSpec == null) firstSpec = spec;
                var layers = spec.particleLayers();
                for (var i = 0; i < buffer.count(); i++) {
                    if (!layers.matches(buffer.layer(i))) continue;
                    sum += Math.max(0f, buffer.alpha(i));
                    if (!any) {
                        r = buffer.colorR(i);
                        g = buffer.colorG(i);
                        b = buffer.colorB(i);
                        any = true;
                    }
                }
            }
        }
        if (firstSpec == null) return;
        var alpha = Math.min(sum, cap);
        if (alpha <= 0.001f) return;

        var device = RenderSystem.getDevice();
        GpuBufferSlice color;
        var memory = device.createCommandEncoder().transientMemory();
        try (var mapped = memory.allocateGpuMapped(4 * Float.BYTES, Float.BYTES, GpuBuffer.USAGE_VERTEX)) {
            mapped.data().putFloat(r).putFloat(g).putFloat(b).putFloat(alpha);
            color = mapped.slice();
        }
        var pipeline = screenFlashPipeline(firstSpec);
        var encoder = device.createCommandEncoder();
        try (var pass = encoder.createRenderPass(
                () -> "VfxGraph Screen Flash", RenderPassLayouts.COLOR_ONLY, target, Optional.empty()
        )) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
            pass.setVertexBuffer(0, quadBuffer.slice());
            pass.setVertexBuffer(1, color);
            var sequential = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
            pass.setIndexBuffer(sequential.getBuffer(6), sequential.type());
            pass.drawIndexed(6, 1, 0, 0, 0);
        }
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
        var particleSpecs = new ArrayList<RenderSpec>(specs.size());
        boolean hasInstancedTex = false, hasBlockMesh = false;
        for (var spec : specs) {
            if (bloomPass ? !spec.feedsBloom() : spec.bloomOnly()) continue;
            var geometry = spec.geometry();
            if (geometry == RenderSpec.Geometry.DISTORTION_RING || geometry == RenderSpec.Geometry.SCREEN_FLASH)
                continue;
            particleSpecs.add(spec);
            if (geometry == RenderSpec.Geometry.INSTANCED_TEX) hasInstancedTex = true;
            if (geometry == RenderSpec.Geometry.BLOCK_QUADS) hasBlockMesh = true;
        }
        if (hasBlockMesh && IrisIntegration.isShaderPackInUse()) hasBlockMesh = false;
        var hasSurfaces = !surfaces.isEmpty();

        if (batch != null && clear && depth != null) batch.depthSource = null;
        var empty = buffer.count() == 0 && buffer.strips().count() == 0 && (arcBuffer == null || arcBuffer.count() == 0)
                && !(hasInstancedTex && instanceGeometry != null && !instanceGeometry.isEmpty())
                && !(hasBlockMesh && blockGeometry != null && !blockGeometry.isEmpty());
        if (!hasSurfaces && (particleSpecs.isEmpty() || empty)) {
            if (clear) clearTarget(device, target, depth);
            return;
        }

        var cameraSlice = writeCamera(camera);
        var encoder = device.createCommandEncoder();
        var preClearedDepth = false;
        var sampledDepth = farView;
        var reuseDepth = batch != null && batch.depthSource == depth;
        if (depth != null && !transform.ignoreSceneDepth()
                && (reuseDepth || hasDepthConsumer(buffer, particleSpecs, camera, transform))) {
            if (clear) {
                encoder.clearDepthTexture(depth.texture(), 0.0);
                preClearedDepth = true;
            }
            if (!reuseDepth) {
                if (batch != null) batch.depthSource = null;
                sceneDepth.copyFrom(depth);
                depthCopies++;
                if (batch != null) batch.depthSource = depth;
            }
            sampledDepth = Objects.requireNonNull(sceneDepth.view());
        }
        var clearDepth = depth != null && clear && !preClearedDepth ? OptionalDouble.of(0.0) : OptionalDouble.empty();

        var preparedArcs = prepareArcPass(arcBuffer, camera, transform, bloomPass, particleSpecs);
        var specTextures = resolveSpecTextures(particleSpecs);
        var preparedInstancedTex = hasInstancedTex ? prepareInstancedTexPass(camera, transform) : null;
        Map<RenderSpec, @Nullable ResolvedTexture[]> instancedTexTextures =
                preparedInstancedTex == null ? Map.of() : resolveInstancedTexTextures(particleSpecs);
        var preparedBlockMesh = hasBlockMesh ? prepareBlockMeshPass(camera) : null;
        if (preparedBlockMesh != null && batch != null) batch.depthSource = null;

        try (var renderPass = encoder.createRenderPass(
                () -> particleSpecs.isEmpty() ? "VfxGraph Surfaces" : "VfxGraph " + particleSpecs.getFirst().fragmentShader(),
                Render.passLayout(depth), target,
                clear ? Optional.of(CLEAR_COLOR) : Optional.empty(),
                depth, clearDepth
        )) {
            renderPass.setUniform("GraphCamera", cameraSlice);
            if (hasSurfaces) {
                drawSurfaces(renderPass, surfaces, camera);
            }
            for (var index = 0; index < particleSpecs.size(); index++) {
                var spec = particleSpecs.get(index);
                switch (spec.geometry()) {
                    case CURVE_STRIP -> drawCurveStrips(renderPass, buffer.strips(), camera, transform, spec);
                    case MATERIAL_SURFACE -> {
                        for (int detail = 0; detail < materialGrids.length; detail++) {
                            drawInstanced(renderPass, buffer, camera, materialGrids[detail], transform, spec,
                                    specTextures.get(spec), detail, sampledDepth);
                        }
                    }
                    case MESH ->
                            drawInstanced(renderPass, buffer, camera, cubeBuffer, transform, spec, null, -1, farView);
                    case LINE, RIBBON -> drawTrail(renderPass, buffer, camera, spec, transform);
                    case ARC -> {
                        var arc = preparedArcs.get(index);
                        if (arc != null) drawArcTubes(renderPass, arc);
                    }
                    case INSTANCED_TEX -> {
                        if (preparedInstancedTex != null) {
                            drawInstancedTex(renderPass, preparedInstancedTex, spec, transform.ignoreSceneDepth(),
                                    instancedTexTextures.get(spec), writeInstancedParams(spec));
                        }
                    }
                    case BLOCK_QUADS -> {
                        if (preparedBlockMesh != null) {
                            drawBlockMesh(renderPass, preparedBlockMesh, spec);
                        }
                    }
                    default ->
                            drawInstanced(renderPass, buffer, camera, quadBuffer, transform, spec, specTextures.get(spec), -1, sampledDepth);
                }
            }
        }
    }

    private void drawCurveStrips(RenderPass pass, CurveStripBuffer strips, GraphCamera camera,
                                 WorldTransform transform, RenderSpec spec) {
        int vertices = CurveStripMesh.vertexCount(strips, spec);
        if (vertices == 0) return;
        var slice = writeVertices(Math.multiplyExact(vertices, CurveStripMesh.VERTEX_BYTES),
                out -> CurveStripMesh.write(strips, spec, transform, camera.position(), out));
        pass.setPipeline(RenderSystem.getCompiledPipeline(descriptorFor(spec, transform.ignoreSceneDepth()), pass.activeSubpass()));
        pass.setVertexBuffer(0, slice);
        var sequential = RenderSystem.getSequentialBuffer(PrimitiveTopology.TRIANGLES);
        pass.setIndexBuffer(sequential.getBuffer(vertices), sequential.type());
        pass.drawIndexed(vertices, 1, 0, 0, 0);
    }

    private Map<Integer, PreparedArc> prepareArcPass(@Nullable CurveBuffer arcs, GraphCamera camera,
                                                     WorldTransform transform, boolean bloomPass,
                                                     List<RenderSpec> specs) {
        if (arcs == null || arcs.count() == 0) return Map.of();
        var prepared = new HashMap<Integer, PreparedArc>();
        for (var output : arcOutputs(arcs, specs, bloomPass)) {
            prepared.put(output.index(), prepareArcTubes(arcs, camera, transform, bloomPass, output));
        }
        return prepared;
    }

    private PreparedArc prepareArcTubes(CurveBuffer arcs, GraphCamera camera, WorldTransform transform,
                                        boolean bloomPass, ArcOutput output) {
        var spec = output.spec();
        ArcMesh mesh;
        if (reuseWithinFrame && spec.blend() == RenderSpec.Blend.GLOW) {
            var key = new ArcKey(arcs, spec, new Vector3f(camera.position()), transform);
            var cached = bloomPass ? glowMeshes.remove(key) : null;
            if (cached != null && !cached.vertices().buffer().isClosed() && !cached.indices().buffer().isClosed()) {
                mesh = cached;
                arcReuses++;
            } else {
                mesh = uploadArcMesh(arcs, camera, transform, output);
                if (!bloomPass) glowMeshes.put(key, mesh);
            }
        } else {
            mesh = uploadArcMesh(arcs, camera, transform, output);
        }
        var lightning = writeArcLightning(spec.arc().emission(), bloomPass);
        var pipeline = arcTubePipeline(spec, bloomPass);
        return new PreparedArc(pipeline, mesh, lightning);
    }

    private ArcMesh uploadArcMesh(CurveBuffer arcBuffer, GraphCamera camera, WorldTransform transform,
                                  ArcOutput output) {
        int vertexBytes = Math.multiplyExact(output.vertices(), ARC_TUBE_FORMAT.getVertexSize());
        int indexBytes = Math.multiplyExact(output.indices(), Integer.BYTES);
        var memory = RenderSystem.getDevice().createCommandEncoder().transientMemory();
        try (var vertices = memory.allocateGpuMapped(vertexBytes, Float.BYTES, GpuBuffer.USAGE_VERTEX);
             var indices = memory.allocateGpuMapped(indexBytes, Integer.BYTES, GpuBuffer.USAGE_INDEX)) {
            writeArcMesh(arcBuffer, output.spec(), camera.position(), transform, vertices.data(), indices.data());
            if (vertices.data().position() != vertexBytes || indices.data().position() != indexBytes) {
                throw new IllegalStateException("Arc mesh size mismatch");
            }
            arcBuilds++;
            arcBytes += (long) vertexBytes + indexBytes;
            return new ArcMesh(vertices.slice(), indices.slice(), output.indices());
        }
    }

    private void drawArcTubes(RenderPass pass, PreparedArc prepared) {
        pass.setPipeline(RenderSystem.getCompiledPipeline(prepared.pipeline(), pass.activeSubpass()));
        pass.setUniform("ArcLightning", prepared.lightning());
        var mesh = prepared.mesh();
        pass.setVertexBuffer(0, mesh.vertices());
        pass.setVertexBuffer(1, null);
        pass.setIndexBuffer(mesh.indices().buffer(), IndexType.INT);
        pass.drawIndexed(mesh.indexCount(), 1, Math.toIntExact(mesh.indices().offset() / Integer.BYTES), 0, 0);
    }

    private @Nullable PreparedInstancedTex prepareInstancedTexPass(GraphCamera camera, WorldTransform transform) {
        var geometry = instanceGeometry;
        if (geometry == null || geometry.isEmpty()) return null;
        var vertexCount = geometry.vertexCount();
        var instanceCount = geometry.instanceCount();
        var vertexBytes = Math.multiplyExact(TEX_VERTEX_FORMAT.getVertexSize(), vertexCount);
        var instanceBytes = Math.multiplyExact(INSTANCE_MAT_FORMAT.getVertexSize(), instanceCount);
        var source = Objects.requireNonNull(geometry.vertices());
        var vertices = writeVertices(vertexBytes, out -> out.put(source.slice(0, vertexBytes)));
        var instances = writeVertices(instanceBytes, out ->
                transformInstanceMatrices(Objects.requireNonNull(geometry.instances()), out, instanceCount,
                        camera.relativeTo(geometry.origin()), transform));
        return new PreparedInstancedTex(vertices, instances, vertexCount, instanceCount);
    }

    private Map<RenderSpec, @Nullable ResolvedTexture[]> resolveInstancedTexTextures(List<RenderSpec> specs) {
        var textures = new IdentityHashMap<RenderSpec, @Nullable ResolvedTexture[]>(specs.size());
        var environment = UiEnvironment.get();
        for (var spec : specs) {
            if (spec.geometry() != RenderSpec.Geometry.INSTANCED_TEX) continue;
            ResolvedTexture primary = null;
            ResolvedTexture secondary = null;
            if (spec.texture() != null) {
                primary = environment.resolveTexture(spec.texture());
            }
            if (spec.texture1() != null) {
                secondary = environment.resolveTexture(spec.texture1());
            }
            @Nullable ResolvedTexture[] resolved = {primary, secondary};
            textures.put(spec, resolved);
        }
        return textures;
    }

    private void drawInstancedTex(RenderPass pass, PreparedInstancedTex prepared, RenderSpec spec, boolean ignoreDepthTest,
                                  @Nullable ResolvedTexture @Nullable [] textures, GpuBufferSlice params) {
        pass.setPipeline(RenderSystem.getCompiledPipeline(descriptorFor(spec, ignoreDepthTest), pass.activeSubpass()));
        pass.setUniform("InstancedParams", params);
        var primary = textures == null ? null : textures[0];
        if (primary != null) {
            pass.setUniform("Sampler0", primary.getView(), primary.getSampler());
        } else {
            pass.setUniform("Sampler0", noiseView, noiseSampler);
        }
        var secondary = textures == null ? null : textures[1];
        if (secondary != null) {
            pass.setUniform("Sampler1", secondary.getView(), secondary.getSampler());
        } else {
            pass.setUniform("Sampler1", noiseView, noiseSampler);
        }
        RenderSystem.bindDefaultUniforms(pass);
        pass.setVertexBuffer(0, prepared.vertices());
        pass.setVertexBuffer(1, prepared.instances());
        var mesh = new SequentialMesh(spec.topology(), TEX_VERTEX_FORMAT, prepared.vertexCount());
        mesh.validate(prepared.vertices().length());
        mesh.draw(pass, prepared.instanceCount());
    }

    private void transformInstanceMatrices(ByteBuffer source, ByteBuffer target, int instanceCount,
                                           Vector3f camPos, WorldTransform transform) {
        var identity = transform.isIdentity();
        var scratch = new float[3];
        for (var i = 0; i < instanceCount; i++) {
            var base = i * 64;
            for (var column = 0; column < 3; column++) {
                var offset = base + column * 16;
                var x = source.getFloat(offset);
                var y = source.getFloat(offset + 4);
                var z = source.getFloat(offset + 8);
                var w = source.getFloat(offset + 12);
                if (identity) {
                    target.putFloat(x).putFloat(y).putFloat(z).putFloat(w);
                } else {
                    transform.applyDirection(x, y, z, scratch);
                    target.putFloat(scratch[0]).putFloat(scratch[1]).putFloat(scratch[2]).putFloat(w);
                }
            }
            var tx = source.getFloat(base + 48);
            var ty = source.getFloat(base + 52);
            var tz = source.getFloat(base + 56);
            var tw = source.getFloat(base + 60);
            if (identity) {
                target.putFloat(tx - camPos.x).putFloat(ty - camPos.y)
                        .putFloat(tz - camPos.z).putFloat(tw);
            } else {
                transform.apply(tx, ty, tz, scratch);
                target.putFloat(scratch[0] - camPos.x).putFloat(scratch[1] - camPos.y)
                        .putFloat(scratch[2] - camPos.z).putFloat(tw);
            }
        }
    }

    private @Nullable PreparedBlockMesh prepareBlockMeshPass(GraphCamera camera) {
        var geometry = blockGeometry;
        if (geometry == null || geometry.isEmpty()) return null;
        var bytes = Math.multiplyExact(BLOCK_MESH_FORMAT.getVertexSize(), geometry.vertexCount());
        var vertices = writeVertices(bytes, out -> compactBlockMeshVertices(geometry, out, camera.position()));
        return new PreparedBlockMesh(vertices, Objects.requireNonNull(geometry.layerVertexCounts()));
    }

    private void drawBlockMesh(RenderPass pass, PreparedBlockMesh prepared, RenderSpec spec) {
        var samplers = RenderSystem.getSamplerCache();
        var atlas = Minecraft.getInstance().getTextureManager().getTexture(Sheets.BLOCKS_MAPPER.sheet());
        var atlasSampler = samplers.getSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                FilterMode.LINEAR, FilterMode.NEAREST, true);
        var sequential = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        int offset = 0;
        for (var layer : ChunkSectionLayer.values()) {
            int count = prepared.layerCounts()[layer.ordinal()];
            if (count == 0) continue;
            pass.setPipeline(RenderSystem.getCompiledPipeline(blockMeshPipeline(spec, layer), pass.activeSubpass()));
            pass.setUniform("Sampler0", atlas.textureView(), atlasSampler);
            pass.setUniform("Sampler2", Minecraft.getInstance().gameRenderer.lightmap(),
                    samplers.getClampToEdge(FilterMode.LINEAR));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setVertexBuffer(0, prepared.vertices());
            int indexCount = new SequentialMesh(PrimitiveTopology.QUADS, BLOCK_MESH_FORMAT, count).indices();
            pass.setIndexBuffer(sequential.getBuffer(indexCount), sequential.type());
            pass.drawIndexed(indexCount, 1, 0, offset, 0);
            offset += count;
        }
    }

    private Map<RenderSpec, ResolvedTexture> resolveSpecTextures(List<RenderSpec> specs) {
        Map<RenderSpec, ResolvedTexture> textures = Map.of();
        for (var spec : specs) {
            if (!sceneDepthUsable(spec.geometry())) continue;
            var textureId = spec.texture();
            if (textureId != null) {
                var texture = UiEnvironment.get().resolveTexture(textureId);
                if (texture == null) continue;
                if (textures.isEmpty()) textures = new IdentityHashMap<>(specs.size());
                textures.put(spec, texture);
            }
        }
        return textures;
    }

    private boolean hasDepthConsumer(ParticleBuffer buffer, List<RenderSpec> specs,
                                     GraphCamera camera, WorldTransform transform) {
        for (var spec : specs) {
            if (!sceneDepthUsable(spec.geometry())) continue;
            var layers = spec.particleLayers();
            for (int i = 0; i < buffer.count(); i++) {
                if (spec.geometry() == RenderSpec.Geometry.MATERIAL_SURFACE && buffer.alpha(i) <= 0) continue;
                if (layers.matches(buffer.layer(i)) && particleVisible(buffer, i, camera, transform, spec)) return true;
            }
        }
        return false;
    }

    private void drawInstanced(
            RenderPass pass, ParticleBuffer buffer, GraphCamera camera, GpuBuffer shapeBuffer,
            WorldTransform transform, RenderSpec spec, @Nullable ResolvedTexture texture, int detail, GpuTextureView depthView
    ) {
        var material = detail >= 0;
        var layers = spec.particleLayers();
        var count = buffer.count();
        var matched = 0;
        if (selectedParticles.length < count)
            selectedParticles = new int[Math.max(count, selectedParticles.length * 2)];
        for (var i = 0; i < count; i++) {
            if (material && (buffer.surfaceDetail(i) != detail || buffer.alpha(i) <= 0)) continue;
            if (layers.matches(buffer.layer(i)) && particleVisible(buffer, i, camera, transform, spec)) {
                selectedParticles[matched++] = i;
            }
        }
        if (matched == 0) return;

        var stride = material ? MATERIAL_INSTANCE_FORMAT.getVertexSize() : INSTANCE_STRIDE;
        var instanceCount = matched;
        var camPos = camera.position();
        var identity = transform.isIdentity();
        var instances = writeVertices(Math.multiplyExact(stride, instanceCount), out -> {
            for (var selected = 0; selected < instanceCount; selected++) {
                int particle = selectedParticles[selected];
                writeInstance(buffer, particle, camPos, identity, transform, out);
                if (material) {
                    writeSurfaceNormal(buffer, particle, identity, transform, out);
                    writeSurfaceClip(buffer, particle, transform, camPos, out);
                }
            }
        });

        var billboard = sceneDepthUsable(spec.geometry());
        drawInstancedPass(pass, descriptorFor(spec, transform.ignoreSceneDepth()), shapeBuffer,
                instances, matched, billboard, depthView, texture, shapeMesh(shapeBuffer.size()));
    }

    private void drawInstancedPass(
            RenderPass pass, RenderPipeline pipeline, GpuBuffer shapeBuffer,
            GpuBufferSlice instanceSlice, int count,
            boolean billboard, GpuTextureView depthView, @Nullable ResolvedTexture texture, SequentialMesh mesh
    ) {
        pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
        if (billboard) {
            if (texture == null) {
                pass.setUniform("Sampler0", noiseView, noiseSampler);
            } else {
                pass.setUniform("Sampler0", texture.getView(), texture.getSampler());
            }
            pass.setUniform("Sampler1", depthView, depthSampler);
        }
        pass.setVertexBuffer(0, shapeBuffer.slice());
        pass.setVertexBuffer(1, instanceSlice);
        mesh.draw(pass, count);
    }

    private boolean particleVisible(ParticleBuffer buffer, int i, GraphCamera camera,
                                    WorldTransform transform, RenderSpec spec) {
        if (!(spec.particleBoundsScale() > 0f) || spec.geometry() != RenderSpec.Geometry.QUAD) return true;
        transform.apply(buffer.positionX(i), buffer.positionY(i), buffer.positionZ(i), worldScratch);
        var radius = Math.abs(buffer.size(i)) * spec.particleBoundsScale()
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
        out.putFloat(buffer.size(i));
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
            x = worldScratch[0];
            y = worldScratch[1];
            z = worldScratch[2];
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

    private void drawTrail(
            RenderPass pass,
            ParticleBuffer buffer, GraphCamera camera, RenderSpec spec, WorldTransform transform
    ) {
        var mesh = trailMesh(buffer, spec);
        if (mesh.vertices() == 0) return;
        var vertices = writeVertices(mesh.bytes(), out -> writeTrail(buffer, camera, out, transform, spec));

        pass.setPipeline(RenderSystem.getCompiledPipeline(descriptorFor(spec, transform.ignoreSceneDepth()), pass.activeSubpass()));
        pass.setVertexBuffer(0, vertices);
        pass.setVertexBuffer(1, null);
        mesh.draw(pass, 1);
    }

    public void close() {
        if (closed) return;
        closed = true;
        clearGeometry();
        glowMeshes.clear();
        var failures = new VfxCleanup();
        failures.attempt(resources::close);
        failures.attempt(sceneDepth::close);
        failures.finish();
    }

    private GpuBufferSlice writeCamera(GraphCamera camera) {
        if (batch != null && batch.camera != null && !batch.camera.buffer().isClosed() && lastView.equals(camera.viewRotation())
                && lastProjection.equals(camera.projection())) return batch.camera;
        particleFrustum.set(particleProjection.set(camera.projection()).mul(camera.viewRotation()));
        GpuBufferSlice slice;
        try (var mapped = mapUniform(CAMERA_UBO_SIZE)) {
            Std140Builder.intoBuffer(mapped.data()).putMat4f(camera.viewRotation()).putMat4f(camera.projection());
            slice = mapped.slice();
        }
        cameraUploads++;
        if (batch != null) {
            lastView.set(camera.viewRotation());
            lastProjection.set(camera.projection());
            batch.camera = slice;
        }
        return slice;
    }

    private void drawSurfaces(RenderPass pass, List<SurfaceMesh> surfaces, GraphCamera camera) {
        var totalVerts = 0;
        for (var sm : surfaces) {
            totalVerts += sm.triangles().length / 3;
        }
        if (totalVerts == 0) return;

        var bytes = Math.multiplyExact(SIMPLE_FORMAT.getVertexSize(), totalVerts);
        var camPos = camera.position();
        var vertices = writeVertices(bytes, out -> {
            for (var sm : surfaces) {
                var tris = sm.triangles();
                for (var i = 0; i + 2 < tris.length; i += 3) {
                    putVertex(out, tris[i] - camPos.x, tris[i + 1] - camPos.y, tris[i + 2] - camPos.z,
                            sm.r(), sm.g(), sm.b(), sm.a());
                }
            }
        });

        pass.setPipeline(RenderSystem.getCompiledPipeline(Surface.PIPELINE, pass.activeSubpass()));
        pass.setVertexBuffer(0, vertices);
        pass.setVertexBuffer(1, null);
        var sequential = RenderSystem.getSequentialBuffer(PrimitiveTopology.TRIANGLES);
        var indices = sequential.getBuffer(totalVerts);
        pass.setIndexBuffer(indices, sequential.type());
        pass.drawIndexed(totalVerts, 1, 0, 0, 0);
    }

    private enum Pass {NORMAL, NO_DEPTH, ARC, BLOOM, FLASH, DISTORTION, BLOCK}

    public record SurfaceMesh(float[] triangles, float r, float g, float b, float a) {
    }

    public record ScreenFlashSource(ParticleBuffer buffer, List<RenderSpec> specs, float cap) {
    }

    private record ArcKey(CurveBuffer source, RenderSpec spec, Vector3f camera, WorldTransform transform) {
    }

    private record ArcMesh(GpuBufferSlice vertices, GpuBufferSlice indices, int indexCount) {
    }

    private record PreparedArc(RenderPipeline pipeline, ArcMesh mesh, GpuBufferSlice lightning) {
    }

    public record FrameWork(int depthCopies, int arcBuilds, int arcReuses, long arcBytes, int cameraUploads) {
    }

    public static final class Batch implements AutoCloseable {
        private final Supplier<VfxGraphRenderer> source;
        private @Nullable VfxGraphRenderer renderer;
        private @Nullable GpuTextureView depthSource;
        private @Nullable GpuBufferSlice camera;

        public Batch(Supplier<VfxGraphRenderer> source) {
            this.source = source;
        }

        public VfxGraphRenderer renderer() {
            if (renderer == null) {
                var owner = source.get();
                if (owner.batch != null) throw new IllegalStateException("Nested VFX batch");
                owner.batch = this;
                renderer = owner;
            }
            return renderer;
        }

        @Override
        public void close() {
            if (renderer != null) renderer.batch = null;
            renderer = null;
            depthSource = null;
            camera = null;
        }
    }

    private record PipelineKey(Pass pass, Identifier vertex, Identifier fragment, RenderSpec.Geometry geometry,
                               BlendFunction blend, PrimitiveTopology topology, @Nullable ChunkSectionLayer layer) {
        static PipelineKey fixed(Pass pass, RenderSpec spec, BlendFunction blend) {
            return new PipelineKey(pass, spec.vertexShader(), spec.fragmentShader(), RenderSpec.Geometry.QUAD,
                    blend, PrimitiveTopology.QUADS, null);
        }
    }

    private static final class Surface {
        static final RenderPipeline PIPELINE = buildPipeline("vfx_graph_surface",
                R.shaders.core.vfxgraph_surface, R.shaders.core.vfxgraph_surface,
                CAMERA_BIND_GROUP, SIMPLE_FORMAT, null,
                BlendFunction.TRANSLUCENT, PrimitiveTopology.TRIANGLES, false);
    }

    record ArcOutput(int index, int slot, RenderSpec spec, int vertices, int indices) {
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

    private record PreparedInstancedTex(GpuBufferSlice vertices, GpuBufferSlice instances,
                                        int vertexCount, int instanceCount) {
    }

    private record PreparedBlockMesh(GpuBufferSlice vertices, int[] layerCounts) {
    }
}
