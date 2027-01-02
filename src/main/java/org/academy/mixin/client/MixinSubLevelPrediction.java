package org.academy.mixin.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.academy.internal.client.sublevel.SubLevelPrediction;
import org.academy.internal.common.sublevel.SubLevelInteractionSpace;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
abstract class MixinSubLevelPrediction {
    @Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
    private void academy$read(BlockPos pos, CallbackInfoReturnable<BlockState> result) {
        if (SubLevelInteractionSpace.current() instanceof SubLevelPrediction prediction && prediction.owns(Level.class.cast(this)))
            result.setReturnValue(prediction.read(pos));
    }

    @Inject(method = "getFluidState", at = @At("HEAD"), cancellable = true)
    private void academy$fluid(BlockPos pos, CallbackInfoReturnable<FluidState> result) {
        if (SubLevelInteractionSpace.current() instanceof SubLevelPrediction prediction && prediction.owns(Level.class.cast(this)))
            result.setReturnValue(prediction.read(pos).getFluidState());
    }

    @Inject(method = "getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
            at = @At("HEAD"), cancellable = true)
    private void academy$entity(BlockPos pos, CallbackInfoReturnable<@Nullable BlockEntity> result) {
        if (SubLevelInteractionSpace.current() instanceof SubLevelPrediction prediction && prediction.owns(Level.class.cast(this)))
            result.setReturnValue(null);
    }
}
