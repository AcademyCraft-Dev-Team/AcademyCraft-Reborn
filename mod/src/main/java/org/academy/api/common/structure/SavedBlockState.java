package org.academy.api.common.structure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

public final class SavedBlockState {
    private static final Codec<BlockState> LEGACY = BuiltInRegistries.BLOCK.byNameCodec().dispatch(
            "Name", BlockState::getBlock, block -> {
                var definition = block.getStateDefinition();
                var defaultState = block.defaultBlockState();
                if (definition.isSingletonState()) return MapCodec.unit(defaultState);
                return definition.propertiesCodec().codec().optionalFieldOf("Properties", defaultState);
            });
    public static final Codec<BlockState> CODEC = Codec.withAlternative(BlockState.CODEC, LEGACY);

    private SavedBlockState() {
    }
}
