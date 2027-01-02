package org.academy.internal.client.ability.electromaster.mine;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.TextureBinding;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import net.minecraft.client.renderer.RenderPassLayouts;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.util.*;

@EventBusSubscriber(Dist.CLIENT)
public final class MineDetectRenderer implements AutoCloseable {
    private static final RenderPipeline MASK = RenderPipeline.builder()
            .withLocation(AcademyCraft.academy("pipeline/mine_detect_mask"))
            .withVertexShader(AcademyCraft.academy("core/mine_detect_mask"))
            .withFragmentShader(AcademyCraft.academy("core/mine_detect_mask"))
            .withBindGroupLayout(BindGroupLayout.builder()
                    .withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
                    .withUniform("MineView", UniformType.UNIFORM_BUFFER).build())
            .withVertexBinding(0, VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT)
                    .addAttribute("Color", GpuFormat.RGBA8_UNORM).addAttribute("UV0", GpuFormat.RG32_FLOAT).build())
            .withPrimitiveTopology(PrimitiveTopology.QUADS).withCull(false)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
            .withColorTargetState(ColorTargetState.DEFAULT).build();
    private static final RenderPipeline OUTLINE = RenderPipeline.builder()
            .withLocation(AcademyCraft.academy("pipeline/mine_detect_outline"))
            .withVertexShader(AcademyCraft.academy("core/screen_blit"))
            .withFragmentShader(AcademyCraft.academy("core/mine_detect_outline"))
            .withBindGroupLayout(BindGroupLayout.builder()
                    .withUniform("OreMask", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("HorizontalMask", UniformType.COMBINED_IMAGE_SAMPLER).build())
            .withVertexBinding(0, DefaultVertexFormat.POSITION).withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false).withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build();
    private static final RenderPipeline DILATE = RenderPipeline.builder()
            .withLocation(AcademyCraft.academy("pipeline/mine_detect_dilate"))
            .withVertexShader(AcademyCraft.academy("core/screen_blit"))
            .withFragmentShader(AcademyCraft.academy("core/mine_detect_dilate"))
            .withBindGroupLayout(BindGroupLayout.builder().withUniform("OreMask", UniformType.COMBINED_IMAGE_SAMPLER).build())
            .withVertexBinding(0, DefaultVertexFormat.POSITION).withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false).withColorTargetState(ColorTargetState.DEFAULT).build();
    private final Map<OreScanCache.Cell, MeshBuffer> buffers = new IdentityHashMap<>();
    private @Nullable Targets targets;
    private @Nullable GpuBuffer viewUniform;
    private long frames;

    @SubscribeEvent
    public static void pipelines(RegisterRenderPipelinesEvent event) {
        event.registerStaticPipeline(MASK, RenderPassLayouts.COLOR_DEPTH);
        event.registerStaticPipeline(OUTLINE, RenderPassLayouts.COLOR_ONLY);
        event.registerStaticPipeline(DILATE, RenderPassLayouts.COLOR_ONLY);
    }

    public long frames() {
        return frames;
    }

    public @Nullable TextureTarget mask() {
        return targets == null ? null : targets.mask;
    }

    public void render(OreScanCache scan, Vec3 camera, Matrix4fc view, Matrix4fc projection) {
        buffers.entrySet().removeIf(entry -> {
            if (scan.contains(entry.getKey())) return false;
            entry.getValue().close();
            return true;
        });
        var candidates = scan.cells().stream().filter(cell -> cell.mesh != null
                        && cell.meshRevision == cell.revision
                        && (!buffers.containsKey(cell) || buffers.get(cell).revision != cell.meshRevision))
                .sorted(Comparator.comparingLong(cell -> cell.pos.distanceSquared(scan.x(), scan.y(), scan.z()))).toList();
        long deadline = System.nanoTime() + 1_000_000;
        for (var cell : candidates) {
            var mesh = cell.mesh;
            if (mesh == null) continue;
            var old = buffers.remove(cell);
            if (old != null) old.close();
            if (mesh.vertexCount() > 0) {
                var bytes = MemoryUtil.memAlloc(mesh.vertices().length);
                try {
                    bytes.put(mesh.vertices()).flip();
                    var gpu = RenderSystem.getDevice().createBuffer(() -> "Mine detect cell", GpuBuffer.USAGE_VERTEX, bytes);
                    buffers.put(cell, new MeshBuffer(gpu, mesh.vertexCount() / 4 * 6,
                            mesh.surfaceVertexCount() / 4 * 6, cell.meshRevision));
                } finally {
                    MemoryUtil.memFree(bytes);
                }
            }

            cell.mesh = null;
            if (System.nanoTime() >= deadline) break;
        }
        if (buffers.isEmpty()) return;
        var current = ensureTarget();
        var mask = current.mask;
        var horizontal = current.horizontal;
        var main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        var encoder = RenderSystem.getDevice().createCommandEncoder();

        encoder.clearColorAndDepthTextures(mask.getColorTexture(), new Vector4f(), mask.getDepthTexture(), 0);
        try (var stack = MemoryStack.stackPush()) {
            var data = Std140Builder.onStack(stack, 80);
            data.putMat4f(new Matrix4f(projection).mul(view));
            data.putVec4((float) (scan.x() - camera.x), (float) (scan.y() - camera.y),
                    (float) (scan.z() - camera.z), scan.radius());
            encoder.writeToBuffer(current.viewUniform.slice(), data.get());
        }
        var frustum = new Frustum(new Matrix4f(view), new Matrix4f(projection));
        frustum.prepare(camera.x, camera.y, camera.z);
        var visible = buffers.entrySet().stream().filter(entry -> {
            var p = entry.getKey().pos;
            return p.distanceSquared(scan.x(), scan.y(), scan.z()) <= scan.radiusSquared()
                    && frustum.isVisible(new AABB(p.x(), p.y(), p.z(), p.x() + 8, p.y() + 8, p.z() + 8));
        }).toList();
        var transforms = new DynamicGpuData.Transform[visible.size()];
        for (int i = 0; i < visible.size(); i++) {
            var pos = visible.get(i).getKey().pos;
            transforms[i] = new DynamicGpuData.Transform(new Matrix4f(), new Vector4f(1),
                    new Vector3f((float) (pos.x() - camera.x), (float) (pos.y() - camera.y), (float) (pos.z() - camera.z)), new Matrix4f());
        }
        if (transforms.length == 0) return;
        var slices = RenderSystem.getDynamicUniforms().writeTransforms(transforms);
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        int maxIndices = visible.stream().mapToInt(entry -> entry.getValue().indices).max().orElse(0);
        var indexBuffer = indices.getBuffer(maxIndices);
        try (var pass = encoder.createRenderPass(() -> "Mine detect solid mask", RenderPassLayouts.COLOR_DEPTH, mask.getColorTextureView(), Optional.empty(),
                mask.getDepthTextureView(), OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(MASK, pass.activeSubpass()));
            pass.setUniform("MineView", current.viewUniform.slice());
            pass.setIndexBuffer(indexBuffer, indices.type());
            for (int i = 0; i < visible.size(); i++) {
                var mesh = visible.get(i).getValue();
                pass.setUniform("DynamicTransforms", slices[i]);
                pass.setVertexBuffer(0, mesh.vertices.slice());
                var pos = visible.get(i).getKey().pos;
                int count = pos.fullyInside(scan.x(), scan.y(), scan.z(), scan.radius()) ? mesh.surfaceIndices : mesh.indices;
                pass.drawIndexed(count, 1, 0, 0, 0);
            }
        }
        Render.runBlitPass(horizontal.getColorTextureView(), DILATE, Render.Buffers.getInstance().getFSQuadVBNDC(),
                List.of(new TextureBinding("OreMask", mask.getColorTextureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST))), List.of(), false);
        Render.runBlitPass(main.getColorTextureView(), OUTLINE, Render.Buffers.getInstance().getFSQuadVBNDC(),
                List.of(new TextureBinding("OreMask", mask.getColorTextureView(),
                                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)),
                        new TextureBinding("HorizontalMask", horizontal.getColorTextureView(),
                                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST))), List.of(), false);
        frames++;
    }

    private Targets ensureTarget() {
        var main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        if (viewUniform == null) viewUniform = RenderSystem.getDevice().createBuffer(() -> "Mine detect view",
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 80);
        if (targets != null && targets.mask.width == main.width && targets.mask.height == main.height) return targets;
        releaseTargets();
        var mask = new TextureTarget("Mine detect silhouette mask", main.width, main.height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
        try {
            targets = new Targets(mask, new TextureTarget("Mine detect horizontal outline",
                    main.width, main.height, GpuFormat.RGBA8_UNORM, null), viewUniform);
            return targets;
        } catch (RuntimeException | Error failure) {
            mask.destroyBuffers();
            throw failure;
        }
    }

    private void releaseTargets() {
        if (targets == null) return;
        var previous = targets;
        targets = null;
        previous.mask.destroyBuffers();
        previous.horizontal.destroyBuffers();
    }

    @Override
    public void close() {
        buffers.values().forEach(MeshBuffer::close);
        buffers.clear();
        releaseTargets();
        if (viewUniform != null) viewUniform.close();
        viewUniform = null;
    }

    private record MeshBuffer(GpuBuffer vertices, int indices, int surfaceIndices,
                              long revision) implements AutoCloseable {
        @Override
        public void close() {
            vertices.close();
        }
    }

    private record Targets(TextureTarget mask, TextureTarget horizontal, GpuBuffer viewUniform) {
    }
}
