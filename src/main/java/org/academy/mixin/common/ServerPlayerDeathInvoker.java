package org.academy.mixin.common;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ServerPlayer.class)
public interface ServerPlayerDeathInvoker {
    @Invoker("tellNeutralMobsThatIDied")
    void academy$tellNeutralMobsThatIDied();
}
