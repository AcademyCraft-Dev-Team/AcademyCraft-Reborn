package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.common.world.level.block.ImaginaryDistrictPhase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
abstract class MixinImaginaryDistrictSuffocation {
    @WrapOperation(method = "lambda$isInWall$0", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;isSuffocating(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean academy$canSuffocate(BlockState state, BlockGetter level, BlockPos pos, Operation<Boolean> original) {
        return (ImaginaryDistrictPhase.canPerceive(Entity.class.cast(this))
                || !ImaginaryDistrictPhase.isTemplateBlock(level, pos)) && original.call(state, level, pos);
    }
}
