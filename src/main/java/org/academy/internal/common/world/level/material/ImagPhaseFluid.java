package org.academy.internal.common.world.level.material;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.fluids.FluidType;
import org.academy.internal.common.core.particles.ParticleTypes;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.Blocks;
import org.jspecify.annotations.NonNull;

public abstract class ImagPhaseFluid extends FlowingFluid {
    private static final double SURFACE_INSET = 0.025;

    @Override
    public @NonNull FluidType getFluidType() {
        return Fluids.IMAG_PHASE_TYPE.get();
    }

    @Override
    protected void animateTick(@NonNull Level level, @NonNull BlockPos pos, FluidState state, RandomSource random) {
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
            if (isSame(level.getFluidState(neighborPos).getType())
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
    public @NonNull Fluid getFlowing() {
        return Fluids.FLOWING_IMAG_PHASE.get();
    }

    @Override
    public @NonNull Fluid getSource() {
        return Fluids.IMAG_PHASE.get();
    }

    @Override
    public boolean isSame(@NonNull Fluid fluid) {
        return fluid == Fluids.IMAG_PHASE.get() || fluid == Fluids.FLOWING_IMAG_PHASE.get();
    }

    @Override
    protected boolean canConvertToSource(@NonNull ServerLevel level) {
        return false;
    }

    @Override
    protected void beforeDestroyingBlock(@NonNull LevelAccessor level, @NonNull BlockPos pos, @NonNull BlockState state) {
    }

    @Override
    protected int getSlopeFindDistance(@NonNull LevelReader level) {
        return 4;
    }

    @Override
    protected int getDropOff(@NonNull LevelReader level) {
        return 1;
    }

    @Override
    public @NonNull Item getBucket() {
        return Items.IMAG_PHASE_UNIT.get();
    }

    @Override
    protected int getSpreadDelay(@NonNull Level level, @NonNull BlockPos pos, @NonNull FluidState currentState, @NonNull FluidState newState) {
        return 0;
    }

    @Override
    protected boolean canBeReplacedWith(
            @NonNull FluidState state,
            @NonNull BlockGetter level,
            @NonNull BlockPos pos,
            @NonNull Fluid incomingFluid,
            @NonNull Direction direction
    ) {
        return false;
    }

    @Override
    public int getTickDelay(@NonNull LevelReader level) {
        return 2;
    }

    @Override
    protected float getExplosionResistance() {
        return 50.0F;
    }

    @Override
    protected @NonNull BlockState createLegacyBlock(@NonNull FluidState state) {
        return Blocks.IMAG_PHASE.get().defaultBlockState().setValue(LiquidBlock.LEVEL, getLegacyLevel(state));
    }

    public static final class Flowing extends ImagPhaseFluid {
        @Override
        protected void createFluidStateDefinition(StateDefinition.@NonNull Builder<Fluid, FluidState> builder) {
            super.createFluidStateDefinition(builder);
            builder.add(LEVEL);
        }

        @Override
        public boolean isSource(@NonNull FluidState state) {
            return false;
        }

        @Override
        public int getAmount(FluidState state) {
            return state.getValue(LEVEL);
        }
    }

    public static final class Source extends ImagPhaseFluid {
        @Override
        public boolean isSource(@NonNull FluidState state) {
            return true;
        }

        @Override
        public int getAmount(@NonNull FluidState state) {
            return 8;
        }
    }
}
