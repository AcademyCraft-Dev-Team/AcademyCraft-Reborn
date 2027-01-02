package org.academy.internal.client.renderer.entity.state;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.state.MovingBlockRenderState;
import org.academy.api.common.structure.StructurePose;

abstract class StructureMovingBlockRenderState extends MovingBlockRenderState {
    private static final StructurePose IDENTITY = StructurePose.identity(Vec3.ZERO);
    private StructurePose pose = IDENTITY;

    StructureMovingBlockRenderState(BlockPos position, BlockState state) {
        blockPos = position;
        randomSeedPos = position;
        blockState = state;
    }

    @Override
    public final float getShade(Direction direction, boolean shade) {
        return getShade(direction.getStepX(), direction.getStepY(), direction.getStepZ(), shade);
    }

    @Override
    public final float getShade(float x, float y, float z, boolean shade) {
        if (!shade) return host.getShade(x, y, z, false);
        var normal = pose.localToWorldDirection(new Vec3(x, y, z).normalize());
        return (float) (normal.x * normal.x * host.getShade(normal.x < 0 ? Direction.WEST : Direction.EAST, true)
                + normal.y * normal.y * host.getShade(normal.y < 0 ? Direction.DOWN : Direction.UP, true)
                + normal.z * normal.z * host.getShade(normal.z < 0 ? Direction.NORTH : Direction.SOUTH, true));
    }

    final void updateFrame(ClientLevel level, StructurePose pose) {
        useLevel(level);
        this.pose = pose;
    }

    private BlockPos worldSample(BlockPos localPosition) {
        return BlockPos.containing(pose.localToWorldPoint(Vec3.atCenterOf(localPosition)));
    }

    abstract BlockState localState(BlockPos position);

    @Override
    public final BlockState getBlockState(BlockPos position) {
        var local = localState(position);
        return local.isAir() && host != null ? host.getBlockState(worldSample(position)) : local;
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
