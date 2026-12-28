package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class MixinDarkmatterBlockState {
    @Shadow public abstract Block getBlock();

    @ModifyReturnValue(method = "blocksMotion", at = @At("RETURN"))
    private boolean academy$darkmatterWeatherCover(boolean original) {
        return getBlock() instanceof DarkmatterConfigurableBlock
                ? BlockState.class.cast(this).getValue(DarkmatterConfigurableBlock.WEATHER_COVER)
                : original;
    }

    @ModifyReturnValue(method = "getDestroySpeed", at = @At("RETURN"))
    private float academy$placedHardness(float original, BlockGetter level, BlockPos pos) {
        if (original >= 0 && getBlock() instanceof DarkmatterConfigurableBlock && level != null && pos != null) {
            return DarkmatterConfigurableBlock.profile(level, pos).hardness();
        }
        return original;
    }
}
