package org.academy.addon.mixin.client;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.academy.addon.client.mentalout.CameraSmoothingBridge;
import org.academy.addon.client.mentalout.PlayerControlClientState;
import org.academy.addon.client.mentalout.WideAreaInterferenceClientState;
import org.academy.api.client.ability.ClientAddonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class MixinAddonCamera implements CameraSmoothingBridge, ClientAddonHooks.CameraOverrides {
    @Shadow
    private float depthFar;
    @Shadow
    private float eyeHeight;
    @Shadow
    private float eyeHeightOld;
    @Shadow
    private float fovModifier;
    @Shadow
    private float oldFovModifier;

    @Override
    public CameraSmoothingState academy$captureSmoothingState() {
        return new CameraSmoothingState(eyeHeight, eyeHeightOld, fovModifier, oldFovModifier);
    }

    @Override
    public void academy$restoreSmoothingState(CameraSmoothingState state) {
        eyeHeight = state.eyeHeight();
        eyeHeightOld = state.previousEyeHeight();
        fovModifier = state.fovModifier();
        oldFovModifier = state.previousFovModifier();
    }

    @Inject(
            method = "update",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/Camera;alignWithEntity(F)V",
                    shift = At.Shift.AFTER
            )
    )
    private void academy$applyControlledPlayerView(DeltaTracker ignoredDeltaTracker, CallbackInfo ignoredCi) {
        academy$applyAddonView();
    }

    @Override
    public boolean academy$ignoreViewCollision() {
        return WideAreaInterferenceClientState.hasCameraOverride();
    }

    @Override
    public void academy$applyAddonView() {
        if (PlayerControlClientState.hasControllerView()) {
            Camera.class.cast(this).setRotation(
                    PlayerControlClientState.controllerViewYaw(),
                    PlayerControlClientState.controllerViewPitch()
            );
        }
        if (!WideAreaInterferenceClientState.hasCameraOverride()) return;
        if (WideAreaInterferenceClientState.isRtsView()) {
            WideAreaInterferenceClientState.advanceFrame();
            depthFar = Math.max(depthFar, (float) WideAreaInterferenceClientState.pickDistance());
        }
        Camera.class.cast(this).setPosition(WideAreaInterferenceClientState.cameraPosition());
        Camera.class.cast(this).setRotation(
                WideAreaInterferenceClientState.cameraYaw(),
                WideAreaInterferenceClientState.cameraPitch()
        );
    }

    @Inject(method = "getMaxZoom", at = @At("HEAD"), cancellable = true)
    private void academy$ignoreInterferenceViewCollision(
            float cameraDist,
            CallbackInfoReturnable<Float> cir
    ) {
        if (WideAreaInterferenceClientState.hasCameraOverride()) {
            cir.setReturnValue(cameraDist);
        }
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void academy$disableInterferenceViewOcclusion(
            CameraRenderState cameraState,
            DeltaTracker ignoredDeltaTracker,
            CallbackInfo ignoredCi
    ) {
        if (WideAreaInterferenceClientState.hasCameraOverride()) {
            cameraState.smartCull = false;
        }
    }
}
