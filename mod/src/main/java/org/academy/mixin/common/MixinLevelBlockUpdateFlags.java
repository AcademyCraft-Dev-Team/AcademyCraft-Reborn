package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.academy.api.common.util.BlockUpdateFlags;
import org.academy.api.common.util.ScopedBinding;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Level.class)
abstract class MixinLevelBlockUpdateFlags {
    @WrapOperation(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunk;setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;"))
    private @Nullable BlockState academy$forwardFlags(LevelChunk chunk, BlockPos pos, BlockState state,
                                                       boolean moved, Operation<BlockState> original,
                                                       BlockPos ignoredChangedPos, BlockState ignoredChangedState, int flags, int ignoredLimit) {
        if ((flags & BlockUpdateFlags.UPDATE_SKIP_ALL_SIDEEFFECTS) == 0 && !BlockUpdateFlags.CURRENT.isBound()) {
            return original.call(chunk, pos, state, moved);
        }
        return ScopedBinding.where(BlockUpdateFlags.CURRENT, flags).call(() -> original.call(chunk, pos, state, moved));
    }
}
