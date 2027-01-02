package org.academy.internal.client.renderer.entity.state;

import net.neoforged.neoforge.client.model.lighting.SmoothQuadLighter;
import net.neoforged.neoforge.client.model.lighting.FlatQuadLighter;
import net.neoforged.neoforge.client.model.lighting.QuadLighter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.academy.api.client.render.state.EntityRenderState;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.academy.api.client.render.state.LightCoordsUtil;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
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
    public StructurePose pose = StructurePose.identity(Vec3.ZERO);
    public int projectionEntityId;
    public long runtimeRevision;
    public final List<BlockRenderData> unbatchedBlocks = new ArrayList<>();
    public final List<BatchRenderData> solidBatches = new ArrayList<>();
    public final List<BatchRenderData> cutoutBatches = new ArrayList<>();
    public final List<BatchRenderData> translucentBatches = new ArrayList<>();

    private NativeStructureView cachedView = NativeStructureView.EMPTY;
    private @Nullable Object cachedModels;
    private boolean cachedAmbientOcclusion;
    private boolean cachedCutoutLeaves;
    private final QuadLighter smoothLighter = new SmoothQuadLighter(Minecraft.getInstance().getBlockColors());
    private final QuadLighter flatLighter = new FlatQuadLighter(Minecraft.getInstance().getBlockColors());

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
        for (var block : blocks) block.renderState().updateFrame(level, currentPose);
        var minecraft = Minecraft.getInstance();
        var models = minecraft.getModelManager().getMissingModel();
        boolean ambientOcclusion = Minecraft.useAmbientOcclusion();
        boolean cutoutLeaves = Minecraft.useFancyGraphics();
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
        for (var cell : solidBatches) cell.updateLightAndTint(smoothLighter, flatLighter);
        for (var cell : cutoutBatches) cell.updateLightAndTint(smoothLighter, flatLighter);
        for (var cell : translucentBatches) cell.updateLightAndTint(smoothLighter, flatLighter);
        for (var chest : chests) {
            chest.openness = (float) chestOpenness.applyAsDouble(chest.localPosition);
            chest.lightCoords = LightCoordsUtil.getLightCoords(level,
                    BlockPos.containing(currentPose.localToWorldPoint(Vec3.atCenterOf(chest.localPosition))));
        }
    }

    public void updateCracks(Map<BlockPos, Integer> stages) {
        cracks.clear();
        for (var chest : chests) chest.crackStage = stages.getOrDefault(chest.localPosition, -1);
        if (stages.isEmpty()) return;
        for (var block : blocks) {
            var stage = stages.get(block.localPosition());
            if (stage == null || stage < 0 || stage > 9) continue;
            cracks.add(new CrackRenderData(block.localPosition(), block.renderState(), stage));
        }
    }

    public record CrackRenderData(BlockPos localPosition, LocalMovingBlockRenderState input, int stage) {}

    private static boolean fullyOccluded(NativeStructureView view, BlockPos position) {
        if (view.erosionAt(position) != null) return false;
        for (var direction : Direction.values()) {
            var adjacent = position.relative(direction);
            if (view.erosionAt(adjacent) != null) return false;
            var neighbor = view.getBlockState(adjacent);
            if (neighbor.getFaceOcclusionShape(view, adjacent, direction.getOpposite()) != Shapes.block()) return false;
        }
        return true;
    }

    public record BlockRenderData(BlockPos localPosition, LocalMovingBlockRenderState renderState) {
    }

    public static final class BatchRenderData {
        public final List<BakedQuad> quads;

        public int lightCoords;
        private final LocalMovingBlockRenderState input;
        private final List<BatchedBlockGeometry.LightQuad> lightQuads;
        private final int[] vertexLights;
        private final int[] tintColors;
        private final float[] brightness;

        private BatchRenderData(List<BakedQuad> quads, List<BatchedBlockGeometry.LightQuad> lightQuads,
                                LocalMovingBlockRenderState input) {
            this.quads = quads;
            this.lightQuads = lightQuads;
            this.input = input;
            vertexLights = new int[quads.size() * 4];
            brightness = new float[quads.size() * 4];
            tintColors = new int[quads.size()];
        }

        private void updateLightAndTint(QuadLighter smooth, QuadLighter flat) {
            smooth.reset();
            flat.reset();
            lightCoords = 0;
            var colors = Minecraft.getInstance().getBlockColors();
            for (int index = 0; index < lightQuads.size(); index++) {
                var source = lightQuads.get(index);
                var quad = source.quad();
                var lighter = source.ambientOcclusion() ? smooth : flat;
                lighter.setup(input, input.blockPos, input.blockState);
                lighter.computeLightingForQuad(quad);
                tintColors[index] = quad.isTinted()
                        ? colors.getColor(input.blockState, input, input.blockPos, quad.getTintIndex()) | 0xFF000000 : -1;
                for (int vertex = 0; vertex < 4; vertex++) {
                    int sample = lighter.getComputedLightmap()[vertex];
                    vertexLights[index * 4 + vertex] = sample;
                    brightness[index * 4 + vertex] = lighter.getComputedBrightness()[vertex];
                    lightCoords = LightCoordsUtil.max(lightCoords, sample);
                }
            }
        }

        public int tint(int quad) {
            return tintColors[quad];
        }

        public float brightness(int quad, int vertex) {
            return brightness[quad * 4 + vertex];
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
        public int getMinBuildHeight() {
            return view.getMinBuildHeight();
        }

        @Override
        public int getHeight() {
            return view.getHeight();
        }
    }
}
