package org.academy.addon.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import org.academy.addon.client.mentalout.WideAreaInterferenceClientState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
public abstract class MixinAddonLevelRenderer {
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;setupRender(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;ZZ)V"))
    private void academy$setupInterferenceView(LevelRenderer renderer, Camera camera, Frustum frustum,
                                               boolean captured, boolean spectator, Operation<Void> original) {
        if (!WideAreaInterferenceClientState.hasCameraOverride()) {
            original.call(renderer, camera, frustum, captured, spectator);
            return;
        }
        var minecraft = Minecraft.getInstance();
        boolean smartCull = minecraft.smartCull;
        minecraft.smartCull = false;
        try {
            original.call(renderer, camera, frustum, captured, spectator);
        } finally {
            minecraft.smartCull = smartCull;
        }
    }
}
