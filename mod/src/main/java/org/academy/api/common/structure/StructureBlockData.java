package org.academy.api.common.structure;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record StructureBlockData(BlockState state, @Nullable CompoundTag blockEntityData) {
    public StructureBlockData {
        Objects.requireNonNull(state, "state");
        blockEntityData = blockEntityData == null ? null : blockEntityData.copy();
    }

    public StructureBlockData(BlockState state) {
        this(state, null);
    }

    @Override
    public @Nullable CompoundTag blockEntityData() {
        return blockEntityData == null ? null : blockEntityData.copy();
    }
}
