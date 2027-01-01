package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.academy.internal.server.ability.SovereigntyRecheck;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class MixinSovereigntyPackets {
    @WrapOperation(method = "handleUseItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayerGameMode;useItem(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult academy$use(ServerPlayerGameMode mode, ServerPlayer player, Level level, ItemStack stack,
                                          InteractionHand hand, Operation<InteractionResult> original) {
        return SovereigntyRecheck.check(player, () -> original.call(mode, player, level, stack, hand),
                () -> SovereigntyRecheck.use(player, hand, stack));
    }

    @WrapOperation(method = "handleUseItemOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayerGameMode;useItemOn(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult academy$useOn(ServerPlayerGameMode mode, ServerPlayer player, Level level, ItemStack stack,
                                            InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> original) {
        return SovereigntyRecheck.check(player, () -> original.call(mode, player, level, stack, hand, hit),
                () -> SovereigntyRecheck.useOn(player, hand, stack, hit));
    }

    @WrapOperation(method = "handlePlayerAction", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayerGameMode;handleBlockBreakAction(Lnet/minecraft/core/BlockPos;Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket$Action;Lnet/minecraft/core/Direction;II)V"))
    private void academy$mine(ServerPlayerGameMode mode, BlockPos pos, Action action, Direction face,
                              int height, int sequence, Operation<Void> original) {
        SovereigntyRecheck.check(mode.player, () -> {
            original.call(mode, pos, action, face, height, sequence);
            return InteractionResult.FAIL;
        }, () -> SovereigntyRecheck.mine(mode, pos, action, face, height, sequence));
    }
}
