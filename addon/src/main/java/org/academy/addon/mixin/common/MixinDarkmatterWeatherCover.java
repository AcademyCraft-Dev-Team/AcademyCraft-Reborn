package org.academy.addon.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.academy.addon.common.world.level.block.DarkmatterConfigurableBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Heightmap.Types.class)
abstract class MixinDarkmatterWeatherCover {
    @ModifyReturnValue(method = {"lambda$static$0", "lambda$static$1"}, at = @At("RETURN"), require = 2)
    private static boolean academy$weatherCover(boolean original, BlockState state) {
        return state.getBlock() instanceof DarkmatterConfigurableBlock
                ? state.getValue(DarkmatterConfigurableBlock.WEATHER_COVER) || !state.getFluidState().isEmpty()
                : original;
    }
}
