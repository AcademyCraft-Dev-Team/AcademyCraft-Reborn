package org.academy.api.server.ability.spatial;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record TransferBlockData(BlockState state, @Nullable CompoundTag blockEntityData) {
    public TransferBlockData {
        Objects.requireNonNull(state, "state");
        blockEntityData = blockEntityData == null ? null : blockEntityData.copy();
    }

    public TransferBlockData(BlockState state) {
        this(state, null);
    }

    @Override
    public @Nullable CompoundTag blockEntityData() {
        return blockEntityData == null ? null : blockEntityData.copy();
    }
}
