package org.academy.mixin.common;

import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionResult;
import org.academy.internal.server.ability.SovereigntyRecheck;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
abstract class MixinSovereigntyGameMode {
    @Inject(method = "useItem", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/CommonHooks;onItemRightClick(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"))
    private void academy$use(CallbackInfoReturnable<InteractionResult> ignoredCir) {
        SovereigntyRecheck.reached();
    }

    @Inject(method = "useItemOn", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/CommonHooks;onRightClickBlock(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/neoforged/neoforge/event/entity/player/PlayerInteractEvent$RightClickBlock;"))
    private void academy$block(CallbackInfoReturnable<InteractionResult> ignoredCir) {
        SovereigntyRecheck.reached();
    }

    @Inject(method = "handleBlockBreakAction", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/CommonHooks;onLeftClickBlock(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket$Action;)Lnet/neoforged/neoforge/event/entity/player/PlayerInteractEvent$LeftClickBlock;"))
    private void academy$mine(CallbackInfo ignoredCi) {
        SovereigntyRecheck.reached();
    }
}
