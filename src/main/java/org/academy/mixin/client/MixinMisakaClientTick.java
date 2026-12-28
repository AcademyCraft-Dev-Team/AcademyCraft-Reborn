package org.academy.mixin.client;

import net.minecraft.client.Minecraft;
import org.academy.internal.client.misaka.MisakaClientLifecycleGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MixinMisakaClientTick {
    @Inject(method = "tick", at = @At("HEAD"))
    private void academy$checkSisterLifecycle(CallbackInfo ignoredCi) {
        MisakaClientLifecycleGuard.tick();
    }

    @Inject(method = {"setLevel", "clearClientLevel", "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V"}, at = @At("RETURN"))
    private void academy$clearSisterLifecycle(CallbackInfo ignoredCi) {
        MisakaClientLifecycleGuard.tick();
    }
}
