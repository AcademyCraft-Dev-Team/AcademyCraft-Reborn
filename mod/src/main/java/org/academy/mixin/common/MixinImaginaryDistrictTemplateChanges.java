package org.academy.mixin.common;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.academy.internal.common.world.level.block.ImaginaryDistrictPhase;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class MixinImaginaryDistrictTemplateChanges {
    @Inject(method = "setBlockState", at = @At("HEAD"), cancellable = true)
    private void academy$protectGeneratedBlock(BlockPos pos, BlockState state, boolean ignoredMovedByPiston,
                                              CallbackInfoReturnable<@Nullable BlockState> result) {
        var chunk = LevelChunk.class.cast(this);
        if (!ImaginaryDistrictPhase.blocksChange(chunk, pos)) return;
        var previous = chunk.getBlockState(pos);
        if (!previous.is(state.getBlock()) || previous != state && previous.getFluidState().isSource()) {
            result.setReturnValue(null);
        }
    }
}
