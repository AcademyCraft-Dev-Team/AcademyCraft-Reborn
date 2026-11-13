package org.academy.mixin.common;

import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Player.class)
public interface PlayerDeathInvoker {
    @Invoker("removeEntitiesOnShoulder")
    void academy$removeEntitiesOnShoulder();
}
