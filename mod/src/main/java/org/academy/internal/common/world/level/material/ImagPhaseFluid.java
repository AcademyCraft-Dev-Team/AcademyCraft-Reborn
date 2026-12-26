package org.academy.internal.common.world.level.material;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.WaterFluid;
import org.academy.internal.common.core.particles.ParticleTypes;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.Blocks;

public final class ImagPhaseFluid extends FlowingFluid {
    private static final double SURFACE_INSET = 0.025;

    public ImagPhaseFluid() {
        super(Fluid.Properties.of().descriptionId("fluid.academy.imag_phase")
                .bucketItem(Items.IMAG_PHASE_UNIT.key()).explosionResistance(50.0F)
                .canPushEntity(true).drag(0.8F).pathfindable());
    }

    @Override
    public double getFlowScale(Level level) {
        return WaterFluid.FLOW_SCALE;
    }

    @Override
    protected void animateTick(Level level, BlockPos pos, FluidState state, RandomSource random) {
        var height = Math.max(0.125, state.getOwnHeight());
        var volumeCount = random.nextInt(2, 5);
        for (var i = 0; i < volumeCount; i++) {
            spawnParticle(
                    level,
                    pos.getX() + random.nextDouble(),
                    pos.getY() + SURFACE_INSET + random.nextDouble() * Math.max(0.01, height - SURFACE_INSET * 2.0),
                    pos.getZ() + random.nextDouble()
            );
        }

        for (var direction : Direction.values()) {
            var neighborPos = pos.relative(direction);
            if (level.getFluidState(neighborPos).is(this)
                    || level.getBlockState(neighborPos)
                    .isFaceSturdy(level, neighborPos, direction.getOpposite())
                    || random.nextFloat() >= 0.55F) {
                continue;
            }
            spawnSurfaceParticle(level, pos, direction, height, random);
        }
    }

    private static void spawnSurfaceParticle(
            Level level,
            BlockPos pos,
            Direction direction,
            double height,
            RandomSource random
    ) {
        var x = pos.getX() + SURFACE_INSET + random.nextDouble() * (1.0 - SURFACE_INSET * 2.0);
        var y = pos.getY() + SURFACE_INSET
                + random.nextDouble() * Math.max(0.01, height - SURFACE_INSET * 2.0);
        var z = pos.getZ() + SURFACE_INSET + random.nextDouble() * (1.0 - SURFACE_INSET * 2.0);
        switch (direction) {
            case UP -> y = pos.getY() + height - SURFACE_INSET;
            case DOWN -> y = pos.getY() + SURFACE_INSET;
            case NORTH -> z = pos.getZ() + SURFACE_INSET;
            case SOUTH -> z = pos.getZ() + 1.0 - SURFACE_INSET;
            case WEST -> x = pos.getX() + SURFACE_INSET;
            case EAST -> x = pos.getX() + 1.0 - SURFACE_INSET;
        }
        spawnParticle(level, x, y, z);
    }

    private static void spawnParticle(Level level, double x, double y, double z) {
        level.addParticle(ParticleTypes.IMAG_PHASE_FLUID.get(), x, y, z, 0.0, 0.0, 0.0);
    }

    @Override
    protected boolean canConvertToSource(ServerLevel level) {
        return false;
    }

    @Override
    protected void beforeDestroyingBlock(LevelAccessor level, BlockPos pos, BlockState state) {
    }

    @Override
    protected int getSlopeFindDistance(LevelReader level) {
        return 4;
    }

    @Override
    protected int getDropOff(LevelReader level) {
        return 1;
    }

    @Override
    protected int getSpreadDelay(Level level, BlockPos pos, FluidState currentState, FluidState newState) {
        return 0;
    }

    @Override
    protected boolean canBeReplacedWith(
            FluidState state,
            BlockGetter level,
            BlockPos pos,
            FluidState incomingFluid,
            Direction direction
    ) {
        return false;
    }

    @Override
    public int getTickDelay(LevelReader level) {
        return 2;
    }

    @Override
    protected BlockState createLegacyBlock(FluidState state) {
        return Blocks.IMAG_PHASE.get().defaultBlockState().setValue(LiquidBlock.LEVEL, getLegacyLevel(state));
    }
}
