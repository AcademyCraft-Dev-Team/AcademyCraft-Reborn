package org.academy.addon.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.academy.addon.client.mentalout.WideAreaInterferenceClientState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class MixinBlockEntityRenderDispatcher {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void academy$hideWideAreaBlockEntity(BlockEntity blockEntity, float ignoredPartialTick,
                                                  PoseStack ignoredPose, MultiBufferSource ignoredBuffers, CallbackInfo ci) {
        if (WideAreaInterferenceClientState.isBlockHidden(blockEntity.getBlockPos())) ci.cancel();
    }
}
