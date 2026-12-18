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
    private void academy$maintainMisakaLifecycles(BooleanSupplier haveTime, CallbackInfo ci) {
        MisakaLifecycleGuard.tickServer((MinecraftServer) (Object) this);
    }

    @Inject(method = "stopServer", at = @At("RETURN"))
    private void academy$clearMisakaLifecycles(CallbackInfo ci) {
        MisakaLifecycleGuard.serverStopped((MinecraftServer) (Object) this);
    }
}
