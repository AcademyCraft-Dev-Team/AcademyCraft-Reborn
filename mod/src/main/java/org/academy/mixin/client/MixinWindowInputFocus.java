package org.academy.mixin.client;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import org.academy.api.client.input.InputSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Window.class)
public abstract class MixinWindowInputFocus {
    @Inject(method = "onFocus", at = @At("TAIL"))
    private void academy$cancelUnfocusedTaps(boolean focused, CallbackInfo ignoredCi) {
        var client = Minecraft.getInstance();
        if (!focused && client != null && client.getWindow() == (Object) this) {
            client.execute(InputSystem::cancelPendingTaps);
        }
    }
}
