package org.academy.addon.mixin.client;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.entity.Entity;
import org.academy.addon.client.mentalout.ControlledItemInHandRendererBridge;
import org.academy.addon.client.mentalout.MentalIntrusionClientState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LevelExtractor.class, priority = 1100)
public abstract class MixinAddonLevelExtractor {
    @Inject(method = "extractPlayerState", at = @At("TAIL"))
    private void academy$controlledHands(Camera ignoredCamera, DeltaTracker delta, float ignoredPartialTick,
                                         PlayerRenderState state, CallbackInfo ignoredCi) {
        if (state.hasPlayer) ControlledItemInHandRendererBridge.extract(state, delta.getGameTimeDeltaPartialTick(true));
    }

    @Inject(method = "isEntityVisible", at = @At("HEAD"), cancellable = true)
    private void academy$hideMentalPerceptionTarget(
            Entity entity,
            Frustum ignoredFrustum,
            double ignoredCamX,
            double ignoredCamY,
            double ignoredCamZ,
            float ignoredPartialTicks,
            long ignoredChunkFadeDuration,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (MentalIntrusionClientState.isHidden(entity)) {
            cir.setReturnValue(false);
        }
    }
}
