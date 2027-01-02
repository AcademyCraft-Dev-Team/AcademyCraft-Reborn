package org.academy.api.client.render.post;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.academy.api.client.render.Render;
import org.academy.api.common.util.DirectionalArea;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Consumer;

@EventBusSubscriber(Dist.CLIENT)
final class TranslucentTerrainMask {
    private static final float MASK_DEPTH_SCALE = 0.9999f;
    private static final Mesh EMPTY = new Mesh(null, 0);
    private static final Map<SectionPos, Mesh> MESHES = new HashMap<>();
    private static final Set<SectionPos> DIRTY = new HashSet<>();
    private static @Nullable ClientLevel cachedLevel;
    private static @Nullable BlockStateModelSet cachedModels;
    private TranslucentTerrainMask() {
    }

    static void clear() {
        if (cachedLevel == null) return;
        MESHES.values().forEach(Mesh::close);
        MESHES.clear();
        DIRTY.clear();
        cachedLevel = null;
        cachedModels = null;
    }

    static void blockChanged(BlockPos pos) {
        if (!MESHES.isEmpty()) SectionPos.aroundAndAtBlockPos(pos, key -> DIRTY.add(SectionPos.of(key)));
    }

    @SubscribeEvent
    public static void chunkLoaded(ChunkEvent.Load event) {
        chunkChanged(event);
    }

    @SubscribeEvent
    public static void chunkUnloaded(ChunkEvent.Unload event) {
        chunkChanged(event);
    }

    private static void chunkChanged(ChunkEvent<?> event) {
        if (event.getLevel() != cachedLevel || MESHES.isEmpty()) return;
        var chunk = event.getChunk().getPos();
        for (var section : MESHES.keySet()) {
            if (Math.abs(section.x() - chunk.x()) <= 1 && Math.abs(section.z() - chunk.z()) <= 1) DIRTY.add(section);
        }
    }

    static Consumer<RenderPass> prepare(List<DirectionalArea> areas, GpuSampler sampler, GpuTextureView atlas) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null) {
            clear();
            return pass -> {
            };
        }
        var camera = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        var models = mc.getModelManager().getBlockStateModelSet();
        if (cachedLevel != level || cachedModels != models) clear();
        cachedLevel = level;
        cachedModels = models;
        var visible = visibleSections(level, camera, areas, mc.options.getEffectiveRenderDistance());
        MESHES.entrySet().removeIf(entry -> {
            if (visible.contains(entry.getKey()) && !DIRTY.contains(entry.getKey())) return false;
            entry.getValue().close();
            return true;
        });
        DIRTY.clear();
        for (var pos : visible) {
            if (MESHES.containsKey(pos)) continue;
            var chunk = level.getChunkSource().getChunk(pos.x(), pos.z(), ChunkStatus.FULL, false);
            if (chunk == null) continue;
            var section = chunk.getSection(level.getSectionIndexFromSectionY(pos.y()));
            MESHES.put(pos, build(level, section, pos.origin(), models));
        }
        int count = MESHES.values().stream().mapToInt(Mesh::indices).max().orElse(0);
        if (count == 0) return pass -> {
        };
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        var indexBuffer = indices.getBuffer(count);
        return pass -> {
            pass.setPipeline(RenderSystem.getCompiledPipeline(Render.RenderPipelines.TRANSLUCENT_TERRAIN_MASK, pass.activeSubpass()));
            pass.setUniform("Sampler0", atlas, sampler);
            pass.setIndexBuffer(indexBuffer, indices.type());
            MESHES.forEach((section, mesh) -> draw(pass, camera, section, mesh));
        };
    }

    private static Set<SectionPos> visibleSections(ClientLevel level, CameraRenderState camera,
                                                   List<DirectionalArea> areas, int renderDistance) {
        var visible = new HashSet<SectionPos>();
        int range = (renderDistance + 1) * 16;
        var view = new AABB(camera.blockPos).inflate(range, level.getHeight(), range);
        var eye = new AABB(camera.pos, camera.pos);
        for (var area : areas) {
            double diameter = 2 * area.radius();
            var bounds = AABB.ofSize(area.origin(), diameter, diameter, diameter).minmax(eye).intersect(view);
            int minY = Math.max(level.getMinSectionY(), SectionPos.blockToSectionCoord(bounds.minY));
            int maxY = Math.min(level.getMaxSectionY(), SectionPos.blockToSectionCoord(bounds.maxY));
            if (minY > maxY) continue;
            SectionPos.betweenClosedStream(
                            SectionPos.blockToSectionCoord(bounds.minX), minY, SectionPos.blockToSectionCoord(bounds.minZ),
                            SectionPos.blockToSectionCoord(bounds.maxX), maxY, SectionPos.blockToSectionCoord(bounds.maxZ)
                    ).filter(section -> camera.cullFrustum.isVisible(new AABB(section.origin()).expandTowards(15, 15, 15)))
                    .forEach(visible::add);
        }
        return visible;
    }

    private static void draw(RenderPass pass, CameraRenderState camera, SectionPos section, Mesh mesh) {
        if (mesh.vertices == null) return;
        var transform = new Matrix4f(camera.viewRotationMatrix).scale(MASK_DEPTH_SCALE).translate(
                (float) (section.minBlockX() - camera.pos.x), (float) (section.minBlockY() - camera.pos.y),
                (float) (section.minBlockZ() - camera.pos.z));
        pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(transform));
        pass.setVertexBuffer(0, mesh.vertices.slice());
        pass.drawIndexed(mesh.indices, 1, 0, 0, 0);
    }

    private static Mesh build(ClientLevel level, LevelChunkSection section, BlockPos origin, BlockStateModelSet models) {
        if (section.hasOnlyAir()) return EMPTY;
        var mc = Minecraft.getInstance();
        var blocks = new ModelBlockRenderer(false, true, mc.getBlockColors());
        var fluidModels = mc.getModelManager().getFluidStateModelSet();
        var fluids = new FluidRenderer(fluidModels);
        try (var bytes = new ByteBufferBuilder(4096)) {
            var vertices = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            var pose = new PoseStack().last();
            BlockQuadOutput quads = (x, y, z, quad, instance) -> {
                if (quad.materialInfo().layer() != ChunkSectionLayer.TRANSLUCENT) return;
                pose.pose().translation(x, y, z);
                vertices.putBakedQuad(pose, quad, instance);
            };
            FluidRenderer.Output fluidOutput = (layer, x, y, z, quad, color, brightness, light) -> {
                if (layer != ChunkSectionLayer.TRANSLUCENT) return;
                for (int i = 0; i < BakedQuad.VERTEX_COUNT; i++) {
                    var point = quad.position(i);
                    long uv = quad.packedUV(i);
                    vertices.addVertex(x + point.x(), y + point.y(), z + point.z())
                            .setUv(UVPair.unpackU(uv), UVPair.unpackV(uv)).setColor(color);
                }
            };
            for (var pos : BlockPos.betweenClosed(origin, origin.offset(15, 15, 15))) {
                int x = pos.getX() & 15;
                int y = pos.getY() & 15;
                int z = pos.getZ() & 15;
                var state = section.getBlockState(x, y, z);
                if (state.isAir()) continue;
                var fluid = state.getFluidState();
                if (!fluid.isEmpty() && fluidModels.get(fluid).layer() == ChunkSectionLayer.TRANSLUCENT) {
                    var custom = fluidModels.get(fluid).customRenderer();
                    if (custom == null || !custom.renderFluid(fluids, fluid, level, pos, fluidOutput, state)) {
                        fluids.tesselate(level, pos, fluidOutput, state, fluid);
                    }
                }
                if (state.getRenderShape() != RenderShape.MODEL) continue;
                var model = models.get(state);
                if (model.hasMaterialFlag(level, pos, state, BakedQuad.FLAG_TRANSLUCENT)) {
                    blocks.tesselateBlock(quads, x, y, z, level, pos, state, model, state.getSeed(pos));
                }
            }
            try (var mesh = vertices.build()) {
                if (mesh == null) return EMPTY;
                var buffer = RenderSystem.getDevice().createBuffer(() -> "Transparent section mask",
                        GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
                return new Mesh(buffer, mesh.drawState().indexCount());
            }
        }
    }

    private record Mesh(@Nullable GpuBuffer vertices, int indices) {
        void close() {
            if (vertices != null) vertices.close();
        }
    }
}
