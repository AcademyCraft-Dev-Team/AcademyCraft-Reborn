package org.academy.addon.mixin.common;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.academy.addon.common.world.level.block.entity.RealShapingOrigins;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class MixinRealShapingChunk {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void academy$removeShapingOrigin(BlockPos pos, BlockState state, int flags, CallbackInfoReturnable<BlockState> callback) {
        var previous = callback.getReturnValue();
        if (previous != null && previous != state)
            org.academy.internal.common.erosion.ErodedBlocks.changed((LevelChunk)(Object)this, pos, state);
        if (previous != null) RealShapingOrigins.changed((LevelChunk)(Object)this, pos, previous, state);
    }
}
