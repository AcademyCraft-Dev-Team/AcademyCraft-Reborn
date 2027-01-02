package org.academy.internal.common.sublevel;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

final class SubLevelMiningRules {
    private SubLevelMiningRules() {
    }

    static boolean canMine(ServerPlayer player, ServerLevel storage, BlockPos position,
                           BlockState state, @Nullable BlockEntity blockEntity) {
        if (state.isAir() || state.getBlock() instanceof LiquidBlock) return false;
        float hardness = state.getDestroySpeed(storage, position);
        if (!Float.isFinite(hardness) || hardness < 0.0f && !player.hasInfiniteMaterials()) return false;
        if (player.blockActionRestricted(storage, position, player.gameMode.getGameModeForPlayer())) return false;
        return state.hasBlockEntity() ? blockEntity != null && !blockEntity.isRemoved()
                && blockEntity.getType().isValid(state) : blockEntity == null;
    }

    static boolean acceptsMessages(ServerPlayer player) {
        return player.connection != null && player.connection.isAcceptingMessages();
    }

    static boolean menuUnavailable(ServerPlayer player) {
        return !acceptsMessages(player)
                || player.connection.getPlayer() != player || player.isSpectator()
                || player.isUsingItem() || player.containerMenu != player.inventoryMenu
                || !player.isAlive() || player.isRemoved();
    }

    static boolean sameTool(ItemStack current, ItemStack expected) {
        return !expected.shouldCauseBlockBreakReset(current);
    }
}
