package org.academy.mixin.common;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.server.time.TemporalRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
public abstract class MixinServerClockManager {
    @Inject(method = "tickChildren", at = @At("HEAD"))
    private void academy$advanceServerClock(CallbackInfo ignoredCi) {
        var server = MinecraftServer.class.cast(this);
        var context = (MinecraftServerContext) server;
        if (!context.hasAcademyCraftServer() || !server.tickRateManager().runsNormally()) return;
        var runtime = (TemporalRuntime) context.getAcademyCraftServer().getTemporalService();
        var level = server.overworld();
        runtime.dispatchServerClockTicks(() -> {
            if (level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) {
                level.setDayTime(level.getDayTime() + level.advanceDaytime());
            }
        });
    }
}
