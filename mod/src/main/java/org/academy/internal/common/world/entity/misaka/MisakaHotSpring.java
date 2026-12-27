package org.academy.internal.common.world.entity.misaka;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jspecify.annotations.Nullable;

public final class MisakaHotSpring {

    public static final double EFFECT_RANGE = 3.0;
    public static final int SOAK_TICKS = 20 * 60;
    public static final int COOLDOWN_DAYS = 3;

    public static final double TOGETHER_RANGE = 6.0;
    private static final int MAX_WATER_DEPTH = 4;
    private static final int SEARCH_XZ = 5;
    private static final int SEARCH_DOWN = 5;
    private static final int SEARCH_UP = 1;

    private MisakaHotSpring() {
    }

    public static boolean isInHotSpringWater(LivingEntity entity) {
        if (!entity.isInWater()) {
            return false;
        }
        Level level = entity.level();
        BlockPos origin = entity.blockPosition();
        for (int dx = -SEARCH_XZ; dx <= SEARCH_XZ; dx++) {
            for (int dz = -SEARCH_XZ; dz <= SEARCH_XZ; dz++) {
                for (int dy = -SEARCH_DOWN; dy <= SEARCH_UP; dy++) {
                    BlockPos heatSource = origin.offset(dx, dy, dz);
                    BlockState state = level.getBlockState(heatSource);
                    if (!state.is(Blocks.MAGMA_BLOCK) || !level.getFluidState(heatSource.above()).isSourceOfType(Fluids.WATER)) {
                        continue;
                    }
                    BlockPos surface = findWaterSurface(level, heatSource);
                    if (surface == null) {
                        continue;
                    }
                    if (isEntityInSpringPool(entity, heatSource, surface)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isEntityInSpringPool(LivingEntity entity, BlockPos heatSource, BlockPos surface) {
        double dx = entity.getX() - (surface.getX() + 0.5);
        double dz = entity.getZ() - (surface.getZ() + 0.5);
        if (dx * dx + dz * dz > EFFECT_RANGE * EFFECT_RANGE) {
            return false;
        }
        double midY = entity.getY() + entity.getBbHeight() * 0.5;

        return midY >= heatSource.getY() && midY <= surface.getY() + 1.5;
    }

    private static @Nullable BlockPos findWaterSurface(Level level, BlockPos heatSource) {
        int maxY = heatSource.getY() + MAX_WATER_DEPTH + 1;
        CollisionContext context = CollisionContext.empty();
        BlockPos.MutableBlockPos pos = heatSource.above().mutable();
        while (pos.getY() <= maxY) {
            BlockState state = level.getBlockState(pos);
            boolean waterSource = level.getFluidState(pos).isSourceOfType(Fluids.WATER);
            if (!waterSource || !state.is(Blocks.WATER) && !isPassable(state, level, pos, context)) {
                if (state.isAir() || isPassable(state, level, pos, context)) {
                    return pos.immutable();
                }
                break;
            }
            pos.move(Direction.UP);
        }
        return null;
    }

    private static boolean isPassable(BlockState state, Level level, BlockPos pos, CollisionContext context) {
        return !state.isAir() && !state.is(Blocks.WATER)
                ? state.getCollisionShape(level, pos, context).isEmpty()
                : true;
    }

    public static boolean areSoakingTogether(LivingEntity a, LivingEntity b) {
        if (a.distanceToSqr(b) > TOGETHER_RANGE * TOGETHER_RANGE) {
            return false;
        }
        return isInHotSpringWater(a) && isInHotSpringWater(b);
    }

    public static Vec3 steamPoint(LivingEntity entity) {
        return new Vec3(entity.getX(), entity.getY() + entity.getBbHeight() * 0.55, entity.getZ());
    }
}
