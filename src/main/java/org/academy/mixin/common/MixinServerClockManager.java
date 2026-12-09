package org.academy.mixin.common;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.clock.ServerClockManager;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.server.time.TemporalRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerClockManager.class)
public abstract class MixinServerClockManager {
    @Shadow private MinecraftServer server;

    @Inject(method = "getGameTime", at = @At("RETURN"), cancellable = true)
    private void academy$useGlobalClockCursor(CallbackInfoReturnable<Long> cir) {
        var context = (MinecraftServerContext) server;
        if (context.hasAcademyCraftServer()) {
            var runtime = (TemporalRuntime) context.getAcademyCraftServer().getTemporalService();
            cir.setReturnValue(runtime.serverClockTime(cir.getReturnValueJ()));
        }
    }
}
