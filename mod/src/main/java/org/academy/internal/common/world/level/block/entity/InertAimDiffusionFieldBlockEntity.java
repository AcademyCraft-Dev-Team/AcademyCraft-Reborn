package org.academy.internal.common.world.level.block.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class InertAimDiffusionFieldBlockEntity extends BlockEntity {
    public InertAimDiffusionFieldBlockEntity(BlockPos pos, BlockState state) {
        super(BlockEntityTypes.INERT_AIM_DIFFUSION_FIELD.get(), pos, state);
    }
}
