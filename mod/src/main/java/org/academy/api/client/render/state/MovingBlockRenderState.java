package org.academy.api.client.render.state;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.jspecify.annotations.Nullable;

public abstract class MovingBlockRenderState implements BlockAndTintGetter {
    public BlockState blockState = Blocks.AIR.defaultBlockState();
    public BlockPos blockPos = BlockPos.ZERO;
    public BlockPos randomSeedPos = BlockPos.ZERO;
    protected ClientLevel host;

    public void useLevel(ClientLevel level) {
        host = level;
    }

    @Override
    public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
        return null;
    }

    @Override
    public float getShade(Direction side, boolean shade) {
        return host.getShade(side, shade);
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return host.getLightEngine();
    }

    @Override
    public int getBlockTint(BlockPos pos, ColorResolver color) {
        return host.getBlockTint(pos, color);
    }

    @Override
    public int getMinBuildHeight() {
        return host.getMinBuildHeight();
    }

    @Override
    public int getHeight() {
        return host.getHeight();
    }
}
