package org.academy.internal.server.ability;

import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Supplier;

public final class SovereigntyRecheck {
    private static final ThreadLocal<@Nullable SovereigntyRecheck> CURRENT = new ThreadLocal<>();
    private boolean reached;

    private SovereigntyRecheck() {}

    public static void reached() {
        var probe = CURRENT.get();
        if (probe != null) probe.reached = true;
    }

    public static InteractionResult check(ServerPlayer player, Supplier<InteractionResult> original,
                                          Supplier<InteractionResult> replay) {
        if (!ControlSovereignty.serverRecheck(player) || CURRENT.get() != null) return original.get();
        var probe = new SovereigntyRecheck();
        CURRENT.set(probe);
        try {
            var result = original.get();
            if (!(result instanceof InteractionResult.Fail) || probe.reached) return result;
            try {
                if (player.isSpectator() || !player.mayBuild() || player.isRemoved() || !player.isAlive()
                        || !ControlSovereignty.serverRecheck(player)) return result;
                return replay.get();
            } catch (RuntimeException | LinkageError failure) {
                ControlSovereignty.warn("server interaction", failure);
                return result;
            }
        } finally {
            CURRENT.remove();
        }
    }

    private static boolean invalid(ServerPlayer player, InteractionHand hand, ItemStack stack) {
        return player.getItemInHand(hand) != stack || stack.isEmpty() || player.isUsingItem()
                || !stack.isItemEnabled(player.level().enabledFeatures()) || player.getCooldowns().isOnCooldown(stack);
    }

    public static InteractionResult use(ServerPlayer player, InteractionHand hand, ItemStack stack) {
        if (invalid(player, hand, stack)) return InteractionResult.FAIL;
        var cancelled = CommonHooks.onItemRightClick(player, hand);
        if (cancelled != null) return cancelled;
        int count = stack.getCount();
        int damage = stack.getDamageValue();
        var result = stack.use(player.level(), player, hand);
        var replacement = result instanceof InteractionResult.Success success
                ? Objects.requireNonNullElse(success.heldItemTransformedTo(), player.getItemInHand(hand))
                : player.getItemInHand(hand);
        if (replacement == stack && count == stack.getCount() && damage == stack.getDamageValue()
                && stack.getUseDuration(player) <= 0) return result;
        if (result instanceof InteractionResult.Fail && replacement.getUseDuration(player) > 0 && !player.isUsingItem())
            return result;
        if (replacement != stack || replacement.isEmpty())
            player.setItemInHand(hand, replacement.isEmpty() ? ItemStack.EMPTY : replacement);
        if (!player.isUsingItem()) player.inventoryMenu.sendAllDataToRemote();
        return result;
    }

    private static boolean blocked(ServerPlayer player, BlockPos pos) {
        var level = player.level();
        return !player.isWithinBlockInteractionRange(pos, 1.0) || level.isOutsideBuildHeight(pos)
                || !level.getWorldBorder().isWithinBounds(pos) || !level.mayInteract(player, pos)
                || level.getServer().isUnderSpawnProtection(level, pos, player);
    }

    public static InteractionResult useOn(ServerPlayer player, InteractionHand hand, ItemStack stack, BlockHitResult hit) {
        var pos = hit.getBlockPos();
        if (invalid(player, hand, stack) || blocked(player, pos)) return InteractionResult.FAIL;
        var level = player.level();
        var state = level.getBlockState(pos);
        if (!state.getBlock().isEnabled(level.enabledFeatures())) return InteractionResult.FAIL;
        var event = CommonHooks.onRightClickBlock(player, hand, pos, hit);
        if (event.isCanceled()) return event.getCancellationResult();
        var context = new UseOnContext(player, hand, hit);
        if (!event.getUseItem().isFalse()) {
            var first = stack.onItemUseFirst(context);
            if (first != InteractionResult.PASS) return first;
        }
        var before = stack.copy();
        boolean sneak = player.isSecondaryUseActive() && !(player.getMainHandItem().doesSneakBypassUse(level, pos, player)
                && player.getOffhandItem().doesSneakBypassUse(level, pos, player));
        if (event.getUseBlock().isTrue() || event.getUseBlock().isDefault() && !sneak) {
            var block = state.useItemOn(player.getItemInHand(hand), level, player, hand, hit);
            if (block.consumesAction()) {
                CriteriaTriggers.ITEM_USED_ON_BLOCK.trigger(player, pos, before);
                return block;
            }
            if (block instanceof InteractionResult.TryEmptyHandInteraction && hand == InteractionHand.MAIN_HAND) {
                var empty = state.useWithoutItem(level, player, hit);
                if (empty.consumesAction()) {
                    CriteriaTriggers.DEFAULT_BLOCK_USE.trigger(player, pos);
                    return empty;
                }
            }
        }
        if (event.getUseItem().isFalse() || !event.getUseItem().isTrue() && invalid(player, hand, stack))
            return InteractionResult.PASS;
        int count = stack.getCount();
        var result = stack.useOn(context);
        if (player.hasInfiniteMaterials()) stack.setCount(count);
        else if (result instanceof InteractionResult.Success success && success.heldItemTransformedTo() != null)
            player.setItemInHand(hand, success.heldItemTransformedTo());
        if (result.consumesAction()) CriteriaTriggers.ITEM_USED_ON_BLOCK.trigger(player, pos, before);
        return result;
    }

    public static InteractionResult mine(ServerPlayerGameMode mode, BlockPos pos, Action action, Direction face,
                                         int height, int sequence) {
        var player = mode.player;
        var level = player.level();
        if (blocked(player, pos) || pos.getY() > height || player.blockActionRestricted(level, pos, mode.getGameModeForPlayer()))
            return InteractionResult.FAIL;
        var event = CommonHooks.onLeftClickBlock(player, pos, face, action);
        if (event.isCanceled()) return InteractionResult.FAIL;
        switch (action) {
            case START_DESTROY_BLOCK -> {
                var state = level.getBlockState(pos);
                if (state.isAir()) return InteractionResult.FAIL;
                if (player.getAbilities().instabuild) {
                    mode.destroyAndAck(pos, sequence, "creative destroy");
                    break;
                }
                mode.destroyProgressStart = mode.gameTicks;
                EnchantmentHelper.onHitBlock(level, player.getMainHandItem(), player, player, EquipmentSlot.MAINHAND,
                        Vec3.atCenterOf(pos), state, item -> player.onEquippedItemBroken(item, EquipmentSlot.MAINHAND));
                if (!event.getUseBlock().isFalse()) state.attack(level, pos, player);
                float progress = state.getDestroyProgress(player, level, pos);
                if (progress >= 1) mode.destroyAndAck(pos, sequence, "insta mine");
                else {
                    if (mode.isDestroyingBlock)
                        player.connection.send(new ClientboundBlockUpdatePacket(mode.destroyPos, level.getBlockState(mode.destroyPos)));
                    mode.isDestroyingBlock = true;
                    mode.destroyPos = pos.immutable();
                    mode.lastSentState = (int) (10 * progress);
                    level.destroyBlockProgress(player.getId(), pos, mode.lastSentState);
                }
            }
            case ABORT_DESTROY_BLOCK -> {
                mode.isDestroyingBlock = false;
                if (!mode.destroyPos.equals(pos)) level.destroyBlockProgress(player.getId(), mode.destroyPos, -1);
                level.destroyBlockProgress(player.getId(), pos, -1);
            }
            case STOP_DESTROY_BLOCK -> {
                var state = level.getBlockState(pos);
                if (!pos.equals(mode.destroyPos) || state.isAir()) return InteractionResult.FAIL;
                float progress = state.getDestroyProgress(player, level, pos) * (mode.gameTicks - mode.destroyProgressStart + 1);
                if (progress >= .7f) {
                    mode.isDestroyingBlock = false;
                    level.destroyBlockProgress(player.getId(), pos, -1);
                    mode.destroyAndAck(pos, sequence, "destroyed");
                } else if (!mode.hasDelayedDestroy) {
                    mode.isDestroyingBlock = false;
                    mode.hasDelayedDestroy = true;
                    mode.delayedDestroyPos = pos;
                    mode.delayedTickStart = mode.destroyProgressStart;
                }
            }
            default -> { return InteractionResult.FAIL; }
        }
        return InteractionResult.PASS;
    }
}
