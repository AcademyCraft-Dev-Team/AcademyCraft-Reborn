package org.academy.api.common.structure;

import com.mojang.serialization.Codec;
import net.minecraft.world.level.block.state.BlockState;

public final class SavedBlockState {
    public static final Codec<BlockState> CODEC = BlockState.CODEC;

    private SavedBlockState() {
    }
}
