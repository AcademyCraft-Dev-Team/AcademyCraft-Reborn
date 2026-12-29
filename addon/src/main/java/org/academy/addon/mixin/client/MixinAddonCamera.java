package org.academy.addon.mixin.client;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import org.academy.addon.client.mentalout.CameraSmoothingBridge;
import org.academy.addon.client.mentalout.PlayerControlClientState;
import org.academy.addon.client.mentalout.WideAreaInterferenceClientState;
import org.academy.api.client.ability.ClientAddonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class MixinAddonCamera implements CameraSmoothingBridge, ClientAddonHooks.CameraOverrides {
    @Shadow
    private float eyeHeight;
    @Shadow
    private float eyeHeightOld;

    @Override
    public CameraSmoothingState academy$captureSmoothingState() {
        var renderer = Minecraft.getInstance().gameRenderer;
        return new CameraSmoothingState(eyeHeight, eyeHeightOld, renderer.fov, renderer.oldFov);
    }

    @Override
    public void academy$restoreSmoothingState(CameraSmoothingState state) {
        eyeHeight = state.eyeHeight();
        eyeHeightOld = state.previousEyeHeight();
        var renderer = Minecraft.getInstance().gameRenderer;
        renderer.fov = state.fovModifier();
        renderer.oldFov = state.previousFovModifier();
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
        if (WideAreaInterferenceClientState.isRtsView()) WideAreaInterferenceClientState.advanceFrame();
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
}
