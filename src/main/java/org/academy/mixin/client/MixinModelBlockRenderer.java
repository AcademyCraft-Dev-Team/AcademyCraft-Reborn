package org.academy.mixin.client;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.client.ability.mentalout.WideAreaInterferenceClientState;
import org.academy.internal.client.render.erosion.ErodedTerrainModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ModelBlockRenderer.class)
public abstract class MixinModelBlockRenderer {
    @Inject(method = "shouldRenderFace(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true)
    private void academy$faceThroughBore(BlockAndTintGetter level, BlockPos ignoredPos, BlockState ignoredState, Direction ignoredDirection,
            BlockPos neighbor, CallbackInfoReturnable<Boolean> result) {
        if (WideAreaInterferenceClientState.isBlockHidden(neighbor)
                || ErodedTerrainModel.cell(neighbor, level.getBlockState(neighbor)) != null)
            result.setReturnValue(true);
    }
    @Inject(method = "tesselateBlock", at = @At("HEAD"), cancellable = true)
    private void academy$hideWideAreaBlock(
            BlockQuadOutput ignoredOutput,
            float ignoredOffsetX,
            float ignoredOffsetY,
            float ignoredOffsetZ,
            BlockAndTintGetter ignoredLevel,
            BlockPos pos,
            BlockState ignoredState,
            BlockStateModel ignoredModel,
            long ignoredSeed,
            CallbackInfo ci
    ) {
        if (WideAreaInterferenceClientState.isBlockHidden(pos)) ci.cancel();
    }
}
