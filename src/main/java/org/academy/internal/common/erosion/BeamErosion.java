package org.academy.internal.common.erosion;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.common.network.BlockDebrisPacket;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.concurrent.ConcurrentHashMap;

public final class BeamErosion {
    private static final MaterialGrid BOTTOM = MaterialGrid.box(0, 0, 0, 16, 8, 16);
    private static final MaterialGrid TOP = MaterialGrid.box(0, 8, 0, 16, 16, 16);
    private static final ConcurrentHashMap<VoxelShape, MaterialGrid> STAIR_GRIDS = new ConcurrentHashMap<>();
    private BeamErosion() {}

    static boolean standardSlab(BlockState state) {
        return state.getBlock().getClass() == SlabBlock.class;
    }

    public static MaterialGrid original(BlockState state) {
        if (standardStair(state)) {
            var shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            return STAIR_GRIDS.computeIfAbsent(shape, MaterialGrid::fromAlignedShape);
        }
        if (!standardSlab(state)) return MaterialGrid.FULL;
        return switch (state.getValue(SlabBlock.TYPE)) {
            case TOP -> TOP;
            case BOTTOM -> BOTTOM;
            case DOUBLE -> MaterialGrid.FULL;
        };
    }

    static boolean standardStair(BlockState state) {
        return state.getBlock().getClass() == StairBlock.class;
    }

    public static boolean hasMaterialModel(BlockState state) {
        return !state.hasBlockEntity() && !state.getBlock().hasDynamicShape()
                && (standardSlab(state) || standardStair(state) || state.isSolidRender() && state.getFluidState().isEmpty());
    }

    public static boolean supports(ServerLevel level, BlockPos pos, BlockState state) {
        return hasMaterialModel(state) && state.getDestroySpeed(level, pos) >= 0
                && (standardSlab(state) || standardStair(state)
                || Block.isShapeFullBlock(state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)));
    }

    public record Edit(ErodedBlocks.@Nullable Cell previous, ErodedBlocks.Cell next) {
        public boolean collapses() { return next.collapses(); }
    }

    public static @Nullable Edit plan(ServerLevel level, BlockPos pos, BlockState state, Vec3 start, Vec3 end, double radius) {
        var previous = ErodedBlocks.at(level, pos);
        var origin = Vec3.atLowerCornerOf(pos);
        var current = previous == null ? new ErodedBlocks.Cell(state, original(state), 0) : previous;
        var remaining = current.solid().melt(start.subtract(origin), end.subtract(origin), radius, MaterialGrid.UNIT,
                original(state), level.getGameTime());
        return remaining == current.solid() ? null : new Edit(previous, current.carve(remaining));
    }

    /** Commits a permitted cut. Only disconnected material inside this block can fall. */
    public static void apply(ServerLevel level, BlockPos pos, Edit edit) {
        var next = edit.next();
        var debris = MaterialGrid.EMPTY;
        if (edit.previous() == null || edit.previous().solid().count() != next.solid().count()) {
            var parts = next.solid().components();
            if (parts.size() > 1) {
                for (var part : parts) {
                    if (!supportedPart(level, pos, part)) debris = debris.union(part);
                }
            }
        }
        var retained = debris.count() == 0 ? next : next.detach(debris);
        if (retained.solid().count() == 0)
            level.setBlock(pos, next.state().getFluidState().createLegacyBlock(), Block.UPDATE_ALL);
        else ErodedBlocks.put(level, pos, retained);
        if (debris.count() != 0) {
            var packet = new BlockDebrisPacket(level.dimension().identifier(), pos,
                    Block.getId(next.state()), debris.withHeat(next.solid().heat()));
            for (var observer : level.players()) {
                if (!ServerPlayerUtil.isOnline(observer)) continue;
                if (observer.distanceToSqr(Vec3.atCenterOf(pos)) <= 48 * 48)
                    MisakaNetworkServer.send(observer, packet);
            }
        }
    }

    private static boolean supportedPart(ServerLevel level, BlockPos pos, MaterialGrid part) {
        for (var face : Direction.values()) {
            var contact = part.shape().getFaceShape(face);
            if (contact.isEmpty()) continue;
            var neighbor = pos.relative(face);
            if (!level.isLoaded(neighbor)) return true;
            var shape = level.getBlockState(neighbor).getCollisionShape(level, neighbor);
            if (Shapes.joinIsNotEmpty(contact, shape.getFaceShape(face.getOpposite()), BooleanOp.AND)) return true;
        }
        return false;
    }
}
