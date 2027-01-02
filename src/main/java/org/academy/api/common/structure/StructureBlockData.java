package org.academy.api.common.structure;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public record StructureBlockData(BlockState state, @Nullable CompoundTag blockEntityData,
                                 Optional<CompoundTag> erosion) {
    public StructureBlockData {
        Objects.requireNonNull(state, "state");
        blockEntityData = blockEntityData == null ? null : blockEntityData.copy();
        erosion = erosion.map(CompoundTag::copy);
    }

    public StructureBlockData(BlockState state, @Nullable CompoundTag blockEntityData) {
        this(state, blockEntityData, Optional.empty());
    }

    public StructureBlockData(BlockState state) {
        this(state, null);
    }

    @Override
    public Optional<CompoundTag> erosion() {
        return erosion.map(CompoundTag::copy);
    }

    @Override
    public @Nullable CompoundTag blockEntityData() {
        return blockEntityData == null ? null : blockEntityData.copy();
    }

    public interface MovableBlock {
        Optional<BlockState> structureModel(BlockState state, CompoundTag data, Optional<UUID> observer);
    }
}
