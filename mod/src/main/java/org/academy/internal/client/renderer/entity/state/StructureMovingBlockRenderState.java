package org.academy.internal.client.renderer.entity.state;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructurePose;

abstract class StructureMovingBlockRenderState extends MovingBlockRenderState {
    private static final StructurePose IDENTITY = StructurePose.identity(Vec3.ZERO);
    private BlockAndTintGetter host = BlockAndTintGetter.EMPTY;
    private StructurePose pose = IDENTITY;

    StructureMovingBlockRenderState(BlockPos position, BlockState state) {
        blockPos = position;
        randomSeedPos = position;
        blockState = state;
    }

    static CardinalLighting rotatedLighting(CardinalLighting host, StructurePose pose) {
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

    final void updateFrame(BlockAndTintGetter host, StructurePose pose, CardinalLighting lighting) {
        this.host = host;
        this.pose = pose;
        cardinalLighting = lighting;
        lightEngine = host.getLightEngine();
    }

    private BlockPos worldSample(BlockPos localPosition) {
        if (host == BlockAndTintGetter.EMPTY) return localPosition;
        return BlockPos.containing(pose.localToWorldPoint(Vec3.atCenterOf(localPosition)));
    }

    abstract BlockState localState(BlockPos position);

    @Override
    public final BlockState getBlockState(BlockPos position) {
        var local = localState(position);
        return local.isAir() && host != BlockAndTintGetter.EMPTY ? host.getBlockState(worldSample(position)) : local;
    }

    @Override
    public final FluidState getFluidState(BlockPos position) {
        return getBlockState(position).getFluidState();
    }

    @Override
    public final int getBrightness(LightLayer layer, BlockPos position) {
        return host.getBrightness(layer, worldSample(position));
    }

    @Override
    public final int getRawBrightness(BlockPos position, int darkening) {
        return host.getRawBrightness(worldSample(position), darkening);
    }

    @Override
    public final int getBlockTint(BlockPos position, ColorResolver color) {
        return host.getBlockTint(worldSample(position), color);
    }
}
