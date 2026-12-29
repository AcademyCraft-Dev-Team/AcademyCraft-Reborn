package org.academy.addon.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.GameRenderer;
import org.academy.addon.client.mentalout.MentalIntrusionClientState;
import org.academy.addon.client.mentalout.PlayerControlClientState;
import org.academy.addon.client.mentalout.WideAreaInterferenceClientState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class MixinAddonGameRenderer {
    @Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
    private void academy$hideIntrusionHands(CallbackInfo ci) {
        if (MentalIntrusionClientState.isActive() && !PlayerControlClientState.isController()) ci.cancel();
    }

    @ModifyReturnValue(method = "getDepthFar", at = @At("RETURN"))
    private float academy$extendInterferenceView(float depth) {
        return WideAreaInterferenceClientState.isRtsView()
                ? Math.max(depth, (float) WideAreaInterferenceClientState.pickDistance()) : depth;
    }
}
