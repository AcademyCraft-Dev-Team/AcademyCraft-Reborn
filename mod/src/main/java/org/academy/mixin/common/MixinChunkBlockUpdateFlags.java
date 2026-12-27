package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.academy.api.common.util.BlockUpdateFlags;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelChunk.class)
abstract class MixinChunkBlockUpdateFlags {
    @WrapOperation(method = "setBlockState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;onPlace(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V"))
    private void academy$onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved,
                                 Operation<Void> original) {
        if ((BlockUpdateFlags.current(moved) & BlockUpdateFlags.UPDATE_SKIP_ON_PLACE) == 0) {
            original.call(state, level, pos, old, moved);
        }
    }

    @WrapOperation(method = "setBlockState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;onRemove(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V"))
    private void academy$onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moved,
                                  Operation<Void> original) {
        if ((BlockUpdateFlags.current(moved) & BlockUpdateFlags.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS) == 0) {
            original.call(state, level, pos, replacement, moved);
        } else if (state.hasBlockEntity() && (!state.is(replacement.getBlock()) || !replacement.hasBlockEntity())) {
            level.removeBlockEntity(pos);
        }
    }
}
