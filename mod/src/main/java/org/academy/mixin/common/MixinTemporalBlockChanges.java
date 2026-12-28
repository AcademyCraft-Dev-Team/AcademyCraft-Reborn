package org.academy.mixin.common;

import org.academy.api.common.util.BlockUpdateFlags;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.server.time.TemporalBlockHistory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelChunk.class)
abstract class MixinTemporalBlockChanges {
    @Shadow @Final private Level level;

    @ModifyExpressionValue(method = "setBlockState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState academy$recordChange(BlockState old, BlockPos pos, BlockState state, boolean movedByPiston) {
        if (old != state && level instanceof ServerLevel server) {
            TemporalBlockHistory.changed(server, pos, old, state, BlockUpdateFlags.current(movedByPiston));
        }
        if (old != state) ErodedBlocks.changed(LevelChunk.class.cast(this), pos, state);
        return old;
    }
}
