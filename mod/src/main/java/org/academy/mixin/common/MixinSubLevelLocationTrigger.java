package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.advancements.triggers.ItemUsedOnLocationTrigger;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.academy.internal.common.sublevel.SubLevelInteractionSpace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemUsedOnLocationTrigger.class)
abstract class MixinSubLevelLocationTrigger {
    @ModifyExpressionValue(method = "trigger(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemInstance;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;level()Lnet/minecraft/server/level/ServerLevel;"))
    private ServerLevel academy$interactionLevel(ServerLevel original, ServerPlayer player) {
        return (ServerLevel) SubLevelInteractionSpace.levelFor(player, original);
    }
}
