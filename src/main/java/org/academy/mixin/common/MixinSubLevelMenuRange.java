package org.academy.mixin.common;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.academy.internal.common.sublevel.SubLevelEnhancementBootstrap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class MixinSubLevelMenuRange {
    @Inject(method = "isWithinBlockInteractionRange", at = @At("HEAD"), cancellable = true)
    private void academy$menuRange(BlockPos pos, double buffer, CallbackInfoReturnable<Boolean> result) {
        if ((Object) this instanceof ServerPlayer actor && actor.containerMenu != actor.inventoryMenu)
            SubLevelEnhancementBootstrap.INTERACTIONS.menuRange(actor, pos, buffer).ifPresent(result::setReturnValue);
    }
}
