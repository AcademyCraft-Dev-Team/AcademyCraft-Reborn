package org.academy.mixin.common;

import net.minecraft.server.MinecraftServer;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

@Mixin(MinecraftServer.class)
public abstract class MixinMisakaLifecycleServer {
    @Inject(method = "tickServer", at = @At("RETURN"))
    private void academy$maintainMisakaLifecycles(BooleanSupplier ignoredHaveTime, CallbackInfo ignoredCi) {
        MisakaLifecycleGuard.tickServer(MinecraftServer.class.cast(this));
    }

    @Inject(method = "stopServer", at = @At("RETURN"))
    private void academy$clearMisakaLifecycles(CallbackInfo ignoredCi) {
        MisakaLifecycleGuard.serverStopped(MinecraftServer.class.cast(this));
    }
}
