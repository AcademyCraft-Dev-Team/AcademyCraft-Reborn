package org.academy.internal.common.structure.upgrade.damage;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.jspecify.annotations.Nullable;

final class DamageShapeView implements BlockGetter, ErodedBlocks.View {
    private final @Nullable DamageDomain domain;
    private final ServerLevel level;
    private int reads;

    DamageShapeView(DamageDomain domain) {
        this(domain.storage(), domain);
    }

    DamageShapeView(ServerLevel level, @Nullable DamageDomain domain) {
        this.level = level;
        this.domain = domain;
    }

    private LevelChunk chunk(BlockPos position) {
        if (++reads > 128 || level.isOutsideBuildHeight(position))
            throw new IllegalStateException("damage_shape_budget");
        var chunk = domain == null ? level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4) : domain.chunk(position);
        if (chunk == null) throw new IllegalStateException("damage_shape_unloaded");
        return chunk;
    }

    public BlockState getBlockState(BlockPos position) {
        return chunk(position).getBlockState(position);
    }

    public ErodedBlocks.@Nullable Cell erosionAt(BlockPos position) {
        return ErodedBlocks.at(chunk(position), position);
    }

    public @Nullable BlockEntity getBlockEntity(BlockPos position) {
        return chunk(position).getBlockEntities().get(position);
    }

    public FluidState getFluidState(BlockPos position) {
        return getBlockState(position).getFluidState();
    }

    public int getHeight() {
        return level.getHeight();
    }

    public int getMinBuildHeight() {
        return level.getMinBuildHeight();
    }
}
