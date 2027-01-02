package org.academy.mixin.client;

import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.client.render.erosion.ErosionRegion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Block.class)
public abstract class MixinModelBlockRenderer {
    @Inject(method = "shouldRenderFace", at = @At("HEAD"), cancellable = true)
    private static void academy$faceThroughBore(BlockState ignoredState, BlockGetter level, BlockPos ignoredPos, Direction ignoredDirection,
                                               BlockPos neighbor, CallbackInfoReturnable<Boolean> result) {
        if (level instanceof BlockAndTintGetter view && ErosionRegion.cell(view, neighbor, level.getBlockState(neighbor)) != null) {
            result.setReturnValue(true);
        }
    }
}
