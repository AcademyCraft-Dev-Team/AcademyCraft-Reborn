package org.academy.internal.client.renderer.entity.state;

import com.mojang.blaze3d.vertex.QuadInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.client.model.ao.EnhancedBlockModelLighter;
import org.academy.api.common.structure.StructurePose;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.structure.space.NativeStructureView;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

public final class NativeStructureProjectionRenderState extends EntityRenderState {
    public final List<BlockRenderData> blocks = new ArrayList<>();
    public final List<ChestRenderData> chests = new ArrayList<>();
    public final List<CrackRenderData> cracks = new ArrayList<>();
    public final List<BlockRenderData> unbatchedBlocks = new ArrayList<>();
    public final List<BatchRenderData> solidBatches = new ArrayList<>();
    public final List<BatchRenderData> cutoutBatches = new ArrayList<>();
    public final List<BatchRenderData> translucentBatches = new ArrayList<>();
    private final BlockModelLighter batchLighter =
            EnhancedBlockModelLighter.newInstance();
    private final QuadInstance batchLightInstance = new QuadInstance();
    public StructurePose pose = StructurePose.identity(Vec3.ZERO);
    public int projectionEntityId;
    public long runtimeRevision;
    private NativeStructureView cachedView = NativeStructureView.EMPTY;
    private @Nullable Object cachedModels;
    private boolean cachedAmbientOcclusion;
    private boolean cachedCutoutLeaves;

    private static boolean fullyOccluded(NativeStructureView view, BlockPos position) {
        if (view.erosionAt(position) != null) return false;
        for (var direction : Direction.values()) {
            var adjacent = position.relative(direction);
            if (view.erosionAt(adjacent) != null) return false;
            var neighbor = view.getBlockState(adjacent);
            if (neighbor.getFaceOcclusionShape(direction.getOpposite()) != Shapes.block()) return false;
        }
        return true;
    }

    public void updateBlocks(NativeStructureView view, ClientLevel level, StructurePose currentPose,
                             ToDoubleFunction<BlockPos> chestOpenness) {
        pose = currentPose;
        boolean contentChanged = cachedView != view;
        if (contentChanged) {
            cachedView = view;
            blocks.clear();
            chests.clear();
            for (var cell : view.cells()) {
                if (!fullyOccluded(view, cell.position())) {
                    if (NativeStructureView.isSingleChestState(cell.state())) {
                        chests.add(new ChestRenderData(cell.position(), cell.state().getValue(ChestBlock.FACING)));
                    } else {
                        blocks.add(new BlockRenderData(cell.position(), new LocalMovingBlockRenderState(view, cell.position())));
                    }
                }
            }
        }
        var lighting = StructureMovingBlockRenderState.rotatedLighting(level.cardinalLighting(), currentPose);
        for (var block : blocks) block.renderState().updateFrame(level, currentPose, lighting);
        var minecraft = Minecraft.getInstance();
        var models = minecraft.getModelManager().getBlockStateModelSet();
        boolean ambientOcclusion = minecraft.options.ambientOcclusion().get();
        boolean cutoutLeaves = minecraft.options.cutoutLeaves().get();
        if (contentChanged || cachedModels != models || cachedAmbientOcclusion != ambientOcclusion
                || cachedCutoutLeaves != cutoutLeaves) {
            cachedModels = models;
            cachedAmbientOcclusion = ambientOcclusion;
            cachedCutoutLeaves = cutoutLeaves;
            var batch = BatchedBlockGeometry.buildCached(view, blocks);
            solidBatches.clear();
            cutoutBatches.clear();
            translucentBatches.clear();
            unbatchedBlocks.clear();
            var inputs = new HashMap<BlockPos, LocalMovingBlockRenderState>();
            for (var block : blocks) {
                inputs.put(block.localPosition(), block.renderState());
                if (!batch.positions().contains(block.localPosition())) unbatchedBlocks.add(block);
            }
            for (var cell : batch.cells()) {
                var data = new BatchRenderData(cell.quads(), cell.lightQuads(), inputs.get(cell.position()));
                switch (cell.layer()) {
                    case SOLID -> solidBatches.add(data);
                    case CUTOUT -> cutoutBatches.add(data);
                    case TRANSLUCENT -> translucentBatches.add(data);
                }
            }
        }
        BlockModelLighter.enableCaching();
        try {
            for (var cell : solidBatches) cell.updateLightAndTint(batchLighter, batchLightInstance);
            for (var cell : cutoutBatches) cell.updateLightAndTint(batchLighter, batchLightInstance);
            for (var cell : translucentBatches) cell.updateLightAndTint(batchLighter, batchLightInstance);
        } finally {
            BlockModelLighter.clearCache();
        }
        for (var chest : chests) {
            chest.openness = (float) chestOpenness.applyAsDouble(chest.localPosition);
            chest.lightCoords = LightCoordsUtil.getLightCoords(level,
                    BlockPos.containing(currentPose.localToWorldPoint(Vec3.atCenterOf(chest.localPosition))));
        }
    }

    public void updateCracks(Map<BlockPos, Integer> stages, ModelManager models) {
        cracks.clear();
        for (var chest : chests) chest.crackStage = stages.getOrDefault(chest.localPosition, -1);
        if (stages.isEmpty()) return;
        var random = RandomSource.createThreadLocalInstance();
        for (var block : blocks) {
            var stage = stages.get(block.localPosition());
            if (stage == null || stage < 0 || stage > 9) continue;
            var local = block.renderState();
            var model = models.getBlockStateModelSet().get(local.blockState);
            random.setSeed(local.blockState.getSeed(block.localPosition()));
            var parts = new ArrayList<BlockStateModelPart>();
            model.collectParts(local, block.localPosition(), local.blockState, random, parts);
            cracks.add(new CrackRenderData(block.localPosition(), local.blockState.getOffset(block.localPosition()),
                    List.copyOf(parts), stage));
        }
    }

    public record CrackRenderData(BlockPos localPosition, Vec3 modelOffset, List<BlockStateModelPart> parts,
                                  int stage) {
    }

    public record BlockRenderData(BlockPos localPosition, LocalMovingBlockRenderState renderState) {
    }

    public static final class BatchRenderData {
        public final List<BakedQuad> quads;
        private final LocalMovingBlockRenderState input;
        private final List<BatchedBlockGeometry.LightQuad> lightQuads;
        private final int[] vertexLights;
        private final int[] quadTints;
        private final short[] vertexBrightness;
        public int lightCoords;
        private int[] tintColors = new int[0];

        private BatchRenderData(List<BakedQuad> quads, List<BatchedBlockGeometry.LightQuad> lightQuads,
                                LocalMovingBlockRenderState input) {
            this.quads = quads;
            this.lightQuads = lightQuads;
            this.input = input;
            vertexLights = new int[quads.size() * 4];
            quadTints = new int[quads.size()];
            vertexBrightness = new short[vertexLights.length];
        }

        private void updateLightAndTint(BlockModelLighter lighter, QuadInstance instance) {
            var sources = Minecraft.getInstance().getBlockColors().getTintSources(input.blockState);
            if (tintColors.length != sources.size()) tintColors = new int[sources.size()];
            for (int index = 0; index < sources.size(); index++) {
                tintColors[index] = sources.get(index).colorInWorld(input.blockState, input, input.blockPos);
            }
            lighter.reset();
            lightCoords = 0;
            for (int index = 0; index < lightQuads.size(); index++) {
                var source = lightQuads.get(index);
                if (source.ambientOcclusion()) {
                    lighter.prepareQuadAmbientOcclusion(input, input.blockState, input.blockPos,
                            source.quad(), instance);
                } else {
                    int flatLight = source.flatFace() == null ? BlockModelLighter.CHECK_LIGHT
                            : lighter.getLightCoords(input.blockState, input, input.blockPos.relative(source.flatFace()));
                    lighter.prepareQuadFlat(input, input.blockState, input.blockPos, flatLight,
                            source.quad(), instance);
                }
                int tint = source.quad().materialInfo().tintIndex();
                quadTints[index] = tint >= 0 && tint < tintColors.length ? tintColors[tint] : -1;
                for (int vertex = 0; vertex < 4; vertex++) {
                    int sample = instance.getLightCoords(vertex);
                    vertexBrightness[index * 4 + vertex] = instance.getBrightness(vertex);
                    vertexLights[index * 4 + vertex] = sample;
                    lightCoords = LightCoordsUtil.max(lightCoords, sample);
                }
            }
        }

        public int quadTint(int quad) {
            return quadTints[quad];
        }

        public short vertexBrightness(int quad, int vertex) {
            return vertexBrightness[quad * 4 + vertex];
        }

        public int vertexColor(int quad, int vertex) {
            return ARGB.scaleRGB(quadTint(quad), vertexBrightness(quad, vertex));
        }

        public int bakedColor(int quad, int vertex) {
            int color = ARGB.multiply(quadTint(quad), quads.get(quad).bakedColors().color(vertex));
            return ARGB.scaleRGB(color, vertexBrightness(quad, vertex));
        }

        public int vertexLight(int quad, int vertex) {
            return vertexLights[quad * 4 + vertex];
        }
    }

    public static final class ChestRenderData {
        public final BlockPos localPosition;
        public final Direction facing;
        public float openness;
        public int lightCoords;
        public int crackStage = -1;

        private ChestRenderData(BlockPos localPosition, Direction facing) {
            this.localPosition = localPosition;
            this.facing = facing;
        }
    }

    public static final class LocalMovingBlockRenderState extends StructureMovingBlockRenderState implements ErodedBlocks.View {
        private final NativeStructureView view;

        LocalMovingBlockRenderState(NativeStructureView view, BlockPos position) {
            super(position, view.getBlockState(position));
            this.view = view;
        }

        @Override
        BlockState localState(BlockPos position) {
            if (!position.equals(blockPos) && view.erosionAt(position) != null) return Blocks.AIR.defaultBlockState();
            return view.getBlockState(position);
        }

        @Override
        public ErodedBlocks.@Nullable Cell erosionAt(BlockPos position) {
            return view.erosionAt(position);
        }

        @Override
        public int getMinY() {
            return view.getMinY();
        }

        @Override
        public int getHeight() {
            return view.getHeight();
        }
    }
}
