package org.academy.mixin.common;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.academy.internal.common.world.level.block.ImaginaryDistrictPhase;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
abstract class MixinImaginaryDistrictBlockDestruction {
    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void academy$protectBeforeDrops(BlockPos pos, boolean ignoredDrops, @Nullable Entity breaker, int ignoredUpdateLimit,
                                            CallbackInfoReturnable<Boolean> result) {
        if (ImaginaryDistrictPhase.blocksChange(Level.class.cast(this), pos)) result.setReturnValue(false);
    }
}
