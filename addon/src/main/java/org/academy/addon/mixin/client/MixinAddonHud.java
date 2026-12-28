package org.academy.addon.mixin.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.academy.addon.client.mentalout.MentalIntrusionClientState;
import org.academy.addon.client.mentalout.PlayerControlClientState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class MixinAddonHud {
    @Inject(method = "renderCrosshair", at = @At("HEAD"), cancellable = true)
    private void academy$hideCrosshair(GuiGraphics ignoredGraphics, DeltaTracker ignoredDeltaTracker, CallbackInfo ci) {
        if (MentalIntrusionClientState.isActive() && !PlayerControlClientState.isController()
                || PlayerControlClientState.isSubject()) ci.cancel();
    }

    @Inject(method = {
            "renderHotbar", "maybeRenderJumpMeter", "maybeRenderExperienceBar", "renderExperienceLevel",
            "maybeRenderSelectedItemName", "maybeRenderVehicleHealth", "renderHealthLevel",
            "renderArmorLevel", "renderFoodLevel", "renderAirLevel"
    }, at = @At("HEAD"), cancellable = true)
    private void academy$replaceControlledStatus(CallbackInfo ci) {
        if (PlayerControlClientState.targetViewState() != null) ci.cancel();
    }
}
