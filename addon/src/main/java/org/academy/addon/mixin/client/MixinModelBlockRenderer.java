package org.academy.addon.mixin.client;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.addon.client.mentalout.WideAreaInterferenceClientState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelBlockRenderer.class)
public abstract class MixinModelBlockRenderer {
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
