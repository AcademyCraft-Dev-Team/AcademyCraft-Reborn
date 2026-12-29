package org.academy.internal.common.world.item;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.academy.api.common.ability.DevelopmentSource;
import org.academy.api.common.energy.AcademyEnergyItem;
import org.academy.internal.common.network.misaka.RequestMisakaPanelPacket;
import org.academy.internal.common.world.entity.misaka.InteractionGate;
import org.academy.internal.common.world.entity.misaka.MisakaInteractionFeedback;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.level.block.AbilityDeveloperBlock;
import org.academy.internal.common.world.level.block.entity.AbilityDeveloperBlockEntity;
import org.academy.internal.server.misaka.MisakaPanelSupport;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;

public final class AbilityControlTabletItem extends Item implements AcademyEnergyItem {
    public static final int ENERGY_CAPACITY = AbilityDeveloperBlockEntity.MAX_ENERGY_STORAGE / 4;

    public AbilityControlTabletItem(Properties properties) {
        super(properties.stacksTo(1).component(ItemDataComponents.ENERGY.get(), 0));
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        // If vanilla EntityInteract missed but we are clearly aiming at a sister, open the
        // Misaka panel via packet instead of Ability Developer (or a silent PASS).
        var aimed = MisakaSisterEntity.findAimedSister(player);
        if (aimed.isPresent()) {
            if (level.isClientSide()) {
                MisakaNetworkClient.send(new RequestMisakaPanelPacket(aimed.get().getUUID()));
            }
            return InteractionResult.SUCCESS.withoutItem();
        }
        if (player instanceof ServerPlayer serverPlayer) {
            AbilityDeveloperBlock.openScreen(serverPlayer, DevelopmentSource.tablet(hand));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult interactLivingEntity(
            ItemStack stack,
            Player player,
            LivingEntity target,
            InteractionHand hand
    ) {
        if (player.level().isClientSide()) {
            return InteractionResult.SUCCESS.withoutItem();
        }
        if (!(player instanceof ServerPlayer serverPlayer) || !(target instanceof MisakaSisterEntity sister)) {
            return InteractionResult.PASS;
        }
        var record = sister.rosterRecord().orElse(null);
        if (record == null) {
            return InteractionResult.PASS;
        }
        String name = serverPlayer.getGameProfile().name();
        if (!InteractionGate.allow(record, name, InteractionGate.Intent.PANEL)) {
            MisakaInteractionFeedback.refuse(sister, serverPlayer);
            return InteractionResult.SUCCESS_SERVER.withoutItem();
        }
        MisakaPanelSupport.sendPanel(serverPlayer, sister);
        InteractionGate.scheduleAfterInteract(
                (serverPlayer.level()).getServer(),
                record,
                name
        );
        return InteractionResult.SUCCESS_SERVER.withoutItem();
    }

    public static int storedEnergy(@Nullable ItemStack stack) {
        if (stack == null || !stack.is(Items.ABILITY_CONTROL_TABLET.get())) return 0;
        return Math.clamp(stack.getOrDefault(ItemDataComponents.ENERGY.get(), 0), 0, ENERGY_CAPACITY);
    }

    public static void setStoredEnergy(@Nullable ItemStack stack, int energy) {
        if (stack == null || !stack.is(Items.ABILITY_CONTROL_TABLET.get())) return;
        stack.set(ItemDataComponents.ENERGY.get(), Math.clamp(energy, 0, ENERGY_CAPACITY));
    }

    @Override
    public int getEnergyStored(ItemStack stack) {
        return storedEnergy(stack);
    }

    @Override
    public int getMaxEnergyStored(ItemStack stack) {
        return ENERGY_CAPACITY;
    }

    @Override
    public int receiveEnergy(@Nullable ItemStack stack, int maxReceive, boolean simulate) {
        if (maxReceive <= 0 || stack == null || !stack.is(this)) return 0;
        var stored = storedEnergy(stack);
        var received = Math.min(maxReceive, ENERGY_CAPACITY - stored);
        if (!simulate && received > 0) setStoredEnergy(stack, stored + received);
        return received;
    }

    @Override
    public int extractEnergy(@Nullable ItemStack stack, int maxExtract, boolean simulate) {
        if (maxExtract <= 0 || stack == null || !stack.is(this)) return 0;
        var stored = storedEnergy(stack);
        var extracted = Math.min(maxExtract, stored);
        if (!simulate && extracted > 0) setStoredEnergy(stack, stored - extracted);
        return extracted;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13.0f * storedEnergy(stack) / ENERGY_CAPACITY);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0x55FF55;
    }
}
