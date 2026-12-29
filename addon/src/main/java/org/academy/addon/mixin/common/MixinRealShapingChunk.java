package org.academy.addon.mixin.common;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.academy.addon.common.world.level.block.entity.RealShapingOrigins;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static org.academy.AcademyServices.WORLD_ACTIONS;

@Mixin(LevelChunk.class)
abstract class MixinRealShapingChunk {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void academy$removeShapingOrigin(BlockPos pos, BlockState state, boolean ignoredMoving, CallbackInfoReturnable<@Nullable BlockState> callback) {
        var previous = callback.getReturnValue();
        if (previous != null && previous != state)
            WORLD_ACTIONS.blockChanged(LevelChunk.class.cast(this), pos, state);
        if (previous != null) RealShapingOrigins.changed(LevelChunk.class.cast(this), pos, previous, state);
    }
}
