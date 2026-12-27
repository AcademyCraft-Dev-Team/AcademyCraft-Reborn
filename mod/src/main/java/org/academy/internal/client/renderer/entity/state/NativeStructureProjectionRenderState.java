package org.academy.internal.client.renderer.entity.state;

import net.neoforged.neoforge.client.model.lighting.SmoothQuadLighter;
import net.neoforged.neoforge.client.model.lighting.FlatQuadLighter;
import net.neoforged.neoforge.client.model.lighting.QuadLighter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.academy.api.client.render.state.MovingBlockRenderState;
import org.academy.api.client.render.state.EntityRenderState;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.academy.api.client.render.state.LightCoordsUtil;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.academy.api.common.structure.StructurePose;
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
    public CardinalLighting batchLighting = CardinalLighting.DEFAULT;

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
                        blocks.add(new BlockRenderData(cell.position(), new LocalMovingBlockRenderState(view, cell)));
                    }
                }
            }
        }
        var lighting = rotatedLighting(CardinalLighting.from(level), currentPose);
        batchLighting = lighting;
        for (var block : blocks) block.renderState().updateFrame(level, currentPose, lighting);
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
        long lightTime = System.nanoTime();
        for (var cell : solidBatches) cell.updateLightAndTint(lightTime, smoothLighter, flatLighter);
        for (var cell : cutoutBatches) cell.updateLightAndTint(lightTime, smoothLighter, flatLighter);
        for (var cell : translucentBatches) cell.updateLightAndTint(lightTime, smoothLighter, flatLighter);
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

    public record CardinalLighting(float down, float up, float north, float south, float west, float east) {
        static final CardinalLighting DEFAULT = new CardinalLighting(0.5f, 1f, 0.8f, 0.8f, 0.6f, 0.6f);

        static CardinalLighting from(ClientLevel level) {
            return new CardinalLighting(level.getShade(Direction.DOWN, true), level.getShade(Direction.UP, true),
                    level.getShade(Direction.NORTH, true), level.getShade(Direction.SOUTH, true),
                    level.getShade(Direction.WEST, true), level.getShade(Direction.EAST, true));
        }

        public float byFace(Direction direction) {
            return switch (direction) {
                case DOWN -> down;
                case UP -> up;
                case NORTH -> north;
                case SOUTH -> south;
                case WEST -> west;
                case EAST -> east;
            };
        }
    }

    private static boolean fullyOccluded(NativeStructureView view, BlockPos position) {
        for (var direction : Direction.values()) {
            var adjacent = position.relative(direction);
            var neighbor = view.getBlockState(adjacent);
            if (neighbor.getFaceOcclusionShape(view, adjacent, direction.getOpposite()) != Shapes.block()) return false;
        }
        return true;
    }

    private static CardinalLighting rotatedLighting(CardinalLighting host, StructurePose pose) {
        return new CardinalLighting(shade(host, pose, Direction.DOWN), shade(host, pose, Direction.UP),
                shade(host, pose, Direction.NORTH), shade(host, pose, Direction.SOUTH),
                shade(host, pose, Direction.WEST), shade(host, pose, Direction.EAST));
    }

    private static float shade(CardinalLighting host, StructurePose pose, Direction direction) {
        var normal = pose.localToWorldDirection(new Vec3(direction.getStepX(), direction.getStepY(), direction.getStepZ()));
        return (float) (normal.x * normal.x * (normal.x < 0 ? host.west() : host.east())
                + normal.y * normal.y * (normal.y < 0 ? host.down() : host.up())
                + normal.z * normal.z * (normal.z < 0 ? host.north() : host.south()));
    }

    public record BlockRenderData(BlockPos localPosition, LocalMovingBlockRenderState renderState) {
    }

    public static final class BatchRenderData {
        private static final long LIGHT_INTERVAL_NANOS = 50_000_000L;
        public final List<BakedQuad> quads;

        public int lightCoords;
        private final LocalMovingBlockRenderState input;
        private final List<BatchedBlockGeometry.LightQuad> lightQuads;
        private final int[] vertexLights;
        private final long refreshPhase;
        private final int[] tintColors;
        private final float[] brightness;
        private long lightEpoch = Long.MIN_VALUE;

        private BatchRenderData(List<BakedQuad> quads, List<BatchedBlockGeometry.LightQuad> lightQuads,
                                LocalMovingBlockRenderState input) {
            this.quads = quads;
            this.lightQuads = lightQuads;
            this.input = input;
            vertexLights = new int[quads.size() * 4];
            brightness = new float[quads.size() * 4];
            tintColors = new int[quads.size()];
            refreshPhase = Math.floorMod(input.blockPos.hashCode() * 0x9E3779B9L, LIGHT_INTERVAL_NANOS);
        }

        private void updateLightAndTint(long now, QuadLighter smooth, QuadLighter flat) {
            long epoch = Math.floorDiv(now + refreshPhase, LIGHT_INTERVAL_NANOS);
            if (lightEpoch == epoch) return;
            lightEpoch = epoch;

            smooth.reset();
            flat.reset();
            lightCoords = 0;
            var colors = Minecraft.getInstance().getBlockColors();
            for (int index = 0; index < lightQuads.size(); index++) {
                var source = lightQuads.get(index);
                var quad = source.quad();
                var lighter = source.ambientOcclusion() ? smooth : flat;
                lighter.setup(input, input.blockPos, input.blockState);
                lighter.computeLightingForQuad(quad.getVertices(), false);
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

    public static final class LocalMovingBlockRenderState extends MovingBlockRenderState {
        private final NativeStructureView view;
        private CardinalLighting cardinalLighting = CardinalLighting.DEFAULT;
        private StructurePose pose = StructurePose.identity(Vec3.ZERO);

        private LocalMovingBlockRenderState(NativeStructureView view, NativeStructureView.Cell cell) {
            this.view = view;
            blockPos = cell.position();
            randomSeedPos = cell.position();
            blockState = cell.state();
        }

        private void updateFrame(ClientLevel host, StructurePose pose, CardinalLighting lighting) {
            useLevel(host);
            this.pose = pose;
            cardinalLighting = lighting;
        }

        @Override
        public float getShade(Direction side, boolean shade) {
            return shade ? cardinalLighting.byFace(side) : host.getShade(side, false);
        }

        private BlockPos worldSample(BlockPos localPosition) {
            return BlockPos.containing(pose.localToWorldPoint(Vec3.atCenterOf(localPosition)));
        }

        @Override
        public BlockState getBlockState(BlockPos position) {
            return view.getBlockState(position);
        }

        @Override
        public FluidState getFluidState(BlockPos position) {
            return view.getFluidState(position);
        }

        @Override
        public int getBrightness(LightLayer layer, BlockPos position) {
            return host.getBrightness(layer, worldSample(position));
        }

        @Override
        public int getRawBrightness(BlockPos position, int darkening) {
            return host.getRawBrightness(worldSample(position), darkening);
        }

        @Override
        public int getBlockTint(BlockPos position, ColorResolver color) {
            return host.getBlockTint(worldSample(position), color);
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
