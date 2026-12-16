package org.academy.internal.common.world.level.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.common.world.level.block.entity.BlockEntityTypes;
import org.academy.internal.common.world.level.block.entity.SolarGenBlockEntity;
import org.jspecify.annotations.Nullable;

/** Shares the single-slot generator container, wireless page and storage format. */
public final class GeothermalGenBlock extends SolarGenBlock {
    private static final MapCodec<GeothermalGenBlock> CODEC = simpleCodec(GeothermalGenBlock::new);

    public GeothermalGenBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<GeothermalGenBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, BlockEntityTypes.GEOTHERMAL_GEN.get(), SolarGenBlockEntity::tick);
    }
}
