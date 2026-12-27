package org.academy.addon.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.academy.addon.client.mentalout.WideAreaInterferenceClientState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = LevelRenderer.class, priority = 1100)
public abstract class MixinAddonLevelRenderer {
    @ModifyExpressionValue(method = "setupRender", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/Minecraft;smartCull:Z"))
    private boolean academy$disableInterferenceViewOcclusion(boolean smartCull) {
        return smartCull && !WideAreaInterferenceClientState.hasCameraOverride();
    }
}
