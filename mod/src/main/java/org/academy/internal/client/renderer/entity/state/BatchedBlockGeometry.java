package org.academy.internal.client.renderer.entity.state;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.academy.api.client.render.state.ChunkSectionLayer;
import org.academy.api.client.render.state.QuadData;
import org.academy.internal.common.structure.space.NativeStructureView;
import org.jspecify.annotations.Nullable;

import java.util.*;

final class BatchedBlockGeometry {
    private static final Map<NativeStructureView, Batch> CACHE = new WeakHashMap<>();
    private static @Nullable Object cachedModels;
    private static boolean cachedAmbientOcclusion;
    private static boolean cachedCutoutLeaves;

    private BatchedBlockGeometry() {
    }

    static synchronized Batch buildCached(NativeStructureView view,
                                          List<NativeStructureProjectionRenderState.BlockRenderData> blocks) {
        var models = Minecraft.getInstance().getModelManager().getMissingModel();
        boolean ambientOcclusion = Minecraft.useAmbientOcclusion();
        boolean cutoutLeaves = Minecraft.useFancyGraphics();
        if (cachedModels != models || cachedAmbientOcclusion != ambientOcclusion
                || cachedCutoutLeaves != cutoutLeaves) {
            CACHE.clear();
            cachedModels = models;
            cachedAmbientOcclusion = ambientOcclusion;
            cachedCutoutLeaves = cutoutLeaves;
        }
        return CACHE.computeIfAbsent(view, local -> build(local, blocks, ambientOcclusion));
    }

    private static Batch build(NativeStructureView view, List<NativeStructureProjectionRenderState.BlockRenderData> blocks,
                               boolean ambientOcclusion) {
        var dispatcher = Minecraft.getInstance().getBlockRenderer();
        var random = RandomSource.create();
        var cells = new ArrayList<Cell>();
        var included = new HashSet<BlockPos>();
        for (var block : blocks) {
            if (view.erosionAt(block.localPosition()) != null) continue;
            var input = new NativeStructureProjectionRenderState.LocalMovingBlockRenderState(view, block.localPosition());
            var state = input.blockState;
            if (state.hasBlockEntity() && !NativeStructureView.isSupportedState(state)
                    || !state.getFluidState().isEmpty()) continue;
            var model = dispatcher.getBlockModel(state);
            var position = block.localPosition();
            var data = model.getModelData(input, position, state, ModelData.EMPTY);
            var offset = Vec3.atLowerCornerOf(position).add(state.getOffset(input, position));
            long seed = state.getSeed(position);
            random.setSeed(seed);
            for (var layer : model.getRenderTypes(state, random, data)) {
                var quads = new ArrayList<BakedQuad>();
                var lights = new ArrayList<LightQuad>();
                boolean smooth = ambientOcclusion && switch (model.useAmbientOcclusion(state, data, layer)) {
                    case TRUE -> true;
                    case DEFAULT -> state.getLightEmission(input, position) == 0;
                    case FALSE -> false;
                };
                for (var face : Direction.values()) {
                    if (!Block.shouldRenderFace(state, input, position, face, position.relative(face))) continue;
                    random.setSeed(seed);
                    collect(model.getQuads(state, face, random, data, layer), offset, smooth, quads, lights);
                }
                random.setSeed(seed);
                collect(model.getQuads(state, null, random, data, layer), offset, smooth, quads, lights);
                if (!quads.isEmpty()) {
                    cells.add(new Cell(position, ChunkSectionLayer.of(layer), List.copyOf(quads), List.copyOf(lights)));
                }
            }
            included.add(position);
        }
        return new Batch(List.copyOf(cells), Set.copyOf(included));
    }

    private static void collect(List<BakedQuad> source, Vec3 offset, boolean smooth,
                                List<BakedQuad> quads, List<LightQuad> lights) {
        for (var quad : source) {
            var vertices = quad.getVertices().clone();
            for (int index = 0; index < vertices.length; index += QuadData.STRIDE) {
                vertices[index] = Float.floatToRawIntBits(Float.intBitsToFloat(vertices[index]) + (float) offset.x);
                vertices[index + 1] = Float.floatToRawIntBits(Float.intBitsToFloat(vertices[index + 1]) + (float) offset.y);
                vertices[index + 2] = Float.floatToRawIntBits(Float.intBitsToFloat(vertices[index + 2]) + (float) offset.z);
            }
            quads.add(new BakedQuad(vertices, quad.getTintIndex(), quad.getDirection(), quad.getSprite(),
                    quad.isShade(), quad.hasAmbientOcclusion()));
            lights.add(new LightQuad(quad, smooth && quad.hasAmbientOcclusion()));
        }
    }

    record LightQuad(BakedQuad quad, boolean ambientOcclusion) {}
    record Cell(BlockPos position, ChunkSectionLayer layer, List<BakedQuad> quads, List<LightQuad> lightQuads) {}
    record Batch(List<Cell> cells, Set<BlockPos> positions) {}
}
