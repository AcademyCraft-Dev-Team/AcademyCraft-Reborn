package org.academy.addon.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.GameRenderer;
import org.academy.addon.client.mentalout.WideAreaInterferenceClientState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameRenderer.class)
public abstract class MixinAddonGameRenderer {
    @ModifyReturnValue(method = "getDepthFar", at = @At("RETURN"))
    private float academy$extendInterferenceView(float depth) {
        return WideAreaInterferenceClientState.isRtsView()
                ? Math.max(depth, (float) WideAreaInterferenceClientState.pickDistance()) : depth;
    }
}
