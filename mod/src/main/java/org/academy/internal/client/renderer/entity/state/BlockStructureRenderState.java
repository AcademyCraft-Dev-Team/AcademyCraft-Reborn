package org.academy.internal.client.renderer.entity.state;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.academy.api.common.structure.BlockStructureSnapshot;
import org.academy.api.common.structure.StructureBlockData;
import org.academy.api.common.structure.StructurePose;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Frame state with a snapshot-stable moving-block cache and neighbor-aware block view.
 */
public final class BlockStructureRenderState extends EntityRenderState {
    public final List<BlockRenderData> blocks = new ArrayList<>();
    private final Long2ObjectMap<BlockState> localStates = new Long2ObjectOpenHashMap<>();
    public float yawDegrees;
    public double pivotX;
    public double pivotZ;
    private BlockStructureSnapshot cachedSnapshot = BlockStructureSnapshot.EMPTY;

    public static BlockState modelState(BlockStructureSnapshot.BlockData block, Optional<UUID> observer) {
        var state = block.state();
        if (state.getRenderShape() == RenderShape.INVISIBLE && state.getBlock() instanceof StructureBlockData.MovableBlock model) {
            return block.blockEntityData().flatMap(data -> model.structureModel(state, data, observer))
                    .orElse(Blocks.AIR.defaultBlockState());
        }
        return state;
    }

    public void updateBlocks(BlockStructureSnapshot snapshot, ClientLevel level) {
        if (cachedSnapshot != snapshot) rebuild(snapshot);
        pivotX = snapshot.pivotX();
        pivotZ = snapshot.pivotZ();
        var pose = StructurePose.fromYawAroundPivot(new Vec3(x, y, z), yawDegrees, new Vec3(pivotX, 0, pivotZ));
        var lighting = StructureMovingBlockRenderState.rotatedLighting(level.cardinalLighting(), pose);
        for (var block : blocks) {
            block.renderState.updateFrame(level, pose, lighting);
        }
    }

    private void rebuild(BlockStructureSnapshot snapshot) {
        cachedSnapshot = snapshot;
        blocks.clear();
        localStates.clear();
        var observer = Optional.ofNullable(Minecraft.getInstance().player).map(player -> player.getUUID());
        for (var block : snapshot.blocks()) {
            localStates.put(block.relativePosition().asLong(), modelState(block, observer));
        }
        for (var block : snapshot.blocks()) {
            var state = localStates.get(block.relativePosition().asLong());
            if (state.getRenderShape() != RenderShape.MODEL || fullyOccluded(block.relativePosition())) {
                continue;
            }
            var movingState = new SnapshotBlockRenderState(localStates, block.relativePosition(), state);
            blocks.add(new BlockRenderData(block.relativePosition(), movingState));
        }
    }

    private boolean fullyOccluded(BlockPos position) {
        for (var direction : Direction.values()) {
            var adjacent = position.relative(direction);
            var neighbor = localStates.get(adjacent.asLong());
            if (neighbor == null
                    || neighbor.getFaceOcclusionShape(direction.getOpposite()) != Shapes.block()) {
                return false;
            }
        }
        return true;
    }

    public record BlockRenderData(
            BlockPos relativePosition,
            SnapshotBlockRenderState renderState
    ) {
    }

    /**
     * Makes each model see adjacent structure cells while retaining world light sampling.
     */
    public static final class SnapshotBlockRenderState extends StructureMovingBlockRenderState {
        private final Long2ObjectMap<BlockState> localStates;

        private SnapshotBlockRenderState(Long2ObjectMap<BlockState> localStates, BlockPos position, BlockState state) {
            super(position, state);
            this.localStates = localStates;
        }

        @Override
        BlockState localState(BlockPos position) {
            return localStates.getOrDefault(position.asLong(), Blocks.AIR.defaultBlockState());
        }
    }
}
