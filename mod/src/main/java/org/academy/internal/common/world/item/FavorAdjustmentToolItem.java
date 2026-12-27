package org.academy.internal.common.world.item;

import net.minecraft.world.InteractionResultHolder;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.academy.internal.common.world.entity.misaka.InteractionGate;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.favor.FavorService;
import org.academy.internal.server.misaka.MisakaComputeContribution;
import org.academy.internal.server.world.level.storage.MisakaSisterRoster;

import java.util.HashSet;
import java.util.Locale;

public final class FavorAdjustmentToolItem extends Item {
    private static final int COOLDOWN_TICKS = 5;

    public FavorAdjustmentToolItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target,
                                                 InteractionHand hand) {
        if (!(target instanceof MisakaSisterEntity sister)) {
            return InteractionResult.PASS;
        }
        return sister.forceMobInteract(player, hand);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.displayClientMessage(Component.translatable("message.academy.favor_tool.aim"), true);
        }
        return InteractionResultHolder.success(player.getItemInHand(hand));
    }

    public void adjustFavor(ServerPlayer player, MisakaSisterEntity sister, ItemStack stack) {
        if (player.getCooldowns().isOnCooldown(stack.getItem())) {
            return;
        }
        player.getCooldowns().addCooldown(stack.getItem(), COOLDOWN_TICKS);
        if (!player.isCreative()) {
            player.displayClientMessage(Component.translatable("message.academy.favor_tool.creative_only"), true);
            return;
        }
        var record = sister.rosterRecord().orElse(null);
        if (record == null) {
            return;
        }
        if (!record.awakened) {
            player.displayClientMessage(Component.translatable("message.academy.favor_tool.unawakened"), true);
            return;
        }
        String name = player.getGameProfile().getName();
        int before = record.favorByPlayerName.getOrDefault(name, 0);
        var previousBeneficiaries = new HashSet<>(FavorService.benevolentNames(record));
        previousBeneficiaries.add(record.lastInteractedBenevolentPlayerName);
        int after = FavorService.adjustFavorDirectly(record, name, player.isShiftKeyDown() ? -1 : 1);
        var server = player.serverLevel().getServer();
        MisakaSisterRoster.get(server).setDirty();
        var relation = Component.translatable("misaka.relation."
                + FavorService.relation(record, name).name().toLowerCase(Locale.ROOT));
        player.displayClientMessage(Component.translatable(
                "message.academy.favor_tool.adjusted", sister.getDisplayName(), before, after, relation), true);
        InteractionGate.scheduleAfterInteract(server, record, name);

        server.execute(() -> MisakaComputeContribution.refreshCpForNames(server, previousBeneficiaries));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.academy.favor_adjustment_tool.tooltip.1")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.academy.favor_adjustment_tool.tooltip.2")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.academy.favor_adjustment_tool.tooltip.3")
                .withStyle(ChatFormatting.DARK_AQUA));
    }
}
