package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.gametest.framework.GameTestInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameTestInfo.class)
public abstract class MixinGameTestInfo {
    @ModifyExpressionValue(method = {"startExecution", "tickInternal"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J"))
    private long academy$testClock(long gameTime) {
        var test = (GameTestInfo) (Object) this;
        return test.getTestName().startsWith("academy:") ? test.getLevel().getServer().getTickCount() : gameTime;
    }
}
