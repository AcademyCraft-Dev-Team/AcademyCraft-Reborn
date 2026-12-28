package org.academy.internal.common.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import org.academy.api.common.energy.AcademyEnergyItem;
import org.academy.api.common.wireless.WirelessUser;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.OptionalDouble;

public final class EnergyChargeHelper {
    private EnergyChargeHelper() {
    }

    public static int charge(@Nullable IEnergyStorage handler) {
        return charge(handler, Integer.MAX_VALUE);
    }

    private static int charge(@Nullable IEnergyStorage handler, int output) {
        if (handler == null) return 0;
        return handler.receiveEnergy(output, false);
    }

    public static boolean chargeItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.getItem() instanceof AcademyEnergyItem energyItem) {
            return energyItem.receiveEnergy(stack, Integer.MAX_VALUE, false) > 0;
        }
        return charge(stack.getCapability(Capabilities.EnergyStorage.ITEM)) > 0;
    }

    public static int transferToItem(@Nullable WirelessUser source, ItemStack stack, int maxTransfer) {
        if (source == null || stack.isEmpty() || maxTransfer <= 0) return 0;
        if (stack.getItem() instanceof AcademyEnergyItem energyItem) {
            return transferToAcademyItem(source, stack, energyItem, maxTransfer);
        }
        return transferToEnergyHandler(
                source,
                stack.getCapability(Capabilities.EnergyStorage.ITEM),
                maxTransfer
        );
    }

    public static int transferToItem(
            @Nullable WirelessUser source,
            @Nullable Container container,
            int slot,
            int maxTransfer
    ) {
        if (source == null || container == null || slot < 0
                || slot >= container.getContainerSize() || maxTransfer <= 0) return 0;
        var stack = container.getItem(slot);
        if (stack.isEmpty()) return 0;
        var transferred = transferToItem(source, stack, maxTransfer);
        if (transferred > 0) container.setChanged();
        return transferred;
    }

    static int transferToAcademyItem(
            WirelessUser source,
            ItemStack stack,
            AcademyEnergyItem target,
            int maxTransfer
    ) {
        var available = source.extractEnergy(maxTransfer, true);
        if (available <= 0) return 0;
        var accepted = target.receiveEnergy(stack, available, true);
        if (accepted <= 0) return 0;
        var extracted = source.extractEnergy(accepted, false);
        if (extracted <= 0) return 0;
        return target.receiveEnergy(stack, extracted, false);
    }

    private static int transferToEnergyHandler(
            WirelessUser source,
            @Nullable IEnergyStorage handler,
            int maxTransfer
    ) {
        if (handler == null) return 0;
        var available = source.extractEnergy(maxTransfer, true);
        if (available <= 0) return 0;
        var accepted = handler.receiveEnergy(available, true);
        if (accepted <= 0 || accepted > available || source.extractEnergy(accepted, true) != accepted) return 0;
        var inserted = handler.receiveEnergy(accepted, false);
        return inserted > 0 ? source.extractEnergy(inserted, false) : 0;
    }

    public static boolean hasEnergyStorage(ItemStack stack) {
        return !stack.isEmpty() && (stack.getItem() instanceof AcademyEnergyItem
                || stack.getCapability(Capabilities.EnergyStorage.ITEM) != null);
    }

    public static boolean isEnergyItemFull(ItemStack stack) {
        if (stack.isEmpty()) return true;
        if (stack.getItem() instanceof AcademyEnergyItem energyItem) {
            return energyItem.receiveEnergy(stack, 1, true) <= 0;
        }

        var handler = stack.getCapability(Capabilities.EnergyStorage.ITEM);
        return handler == null || handler.receiveEnergy(stack.getCount(), true) <= 0;
    }

    public static boolean chargeEquipment(LivingEntity entity) {
        var charged = false;
        for (var slot : EquippedItemSlots.of(entity)) {
            if (isEnergyItemFull(slot.get())) continue;
            var container = slot.chargingContainer();
            var stack = container.getItem(0);
            var accepted = stack.getItem() instanceof AcademyEnergyItem item
                    ? item.receiveEnergy(stack, Integer.MAX_VALUE, false)
                    : charge(stack.getCapability(Capabilities.EnergyStorage.ITEM));
            if (accepted > 0) {
                slot.set(container.getItem(0));
                charged = true;
            }
        }
        return charged;
    }

    public static boolean chargeHotbar(Player player) {
        var charged = false;
        for (var slot = 0; slot < 9; slot++) charged |= chargeItem(player.getInventory().getItem(slot));
        return charged;
    }

    public static boolean hasFullyChargedEquipment(Player player, boolean includeHotbar) {
        var found = false;
        var stacks = new ArrayList<ItemStack>();
        for (var slot : EquippedItemSlots.of(player)) stacks.add(slot.get());
        if (includeHotbar) {
            for (var slot = 0; slot < 9; slot++) stacks.add(player.getInventory().getItem(slot));
        }
        for (var stack : stacks) {
            if (!hasEnergyStorage(stack)) continue;
            found = true;
            if (!isEnergyItemFull(stack)) return false;
        }
        return found;
    }

    public static boolean chargeBlock(Level level, BlockPos pos, @Nullable Direction side) {
        return chargeBlock(level, pos, side, Integer.MAX_VALUE);
    }

    public static boolean chargeBlock(Level level, BlockPos pos, @Nullable Direction side, int output) {
        if (charge(level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, side), output) > 0) return true;
        if (side == null) {
            for (var direction : Direction.values()) {
                if (charge(level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, direction), output) > 0) return true;
            }
        }

        if (level.getBlockEntity(pos) instanceof WirelessUser user) {
            return user.receiveEnergy(output, false) > 0;
        }
        return false;
    }

    public static boolean hasEntityEnergyStorage(LivingEntity entity) {
        if (entity.getCapability(Capabilities.EnergyStorage.ENTITY, null) != null) return true;
        for (var slot : EquippedItemSlots.of(entity)) {
            if (hasEnergyStorage(slot.get())) return true;
        }
        return false;
    }

    public static boolean chargeEntity(LivingEntity entity) {
        var charged = charge(entity.getCapability(Capabilities.EnergyStorage.ENTITY, null)) > 0;
        return chargeEquipment(entity) || charged;
    }

    public static boolean hasBlockEnergyStorage(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof WirelessUser) return true;
        for (var side : Direction.values()) {
            if (level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, side) != null) return true;
        }
        return false;
    }

    public static OptionalDouble blockEnergyFraction(Level level, BlockPos pos) {
        var stored = 0L;
        var capacity = 0L;
        var seen = Collections.newSetFromMap(
                new IdentityHashMap<IEnergyStorage, Boolean>());
        for (var side : Direction.values()) {
            var handler = level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, side);
            if (handler == null || !seen.add(handler)) continue;
            stored += Math.max(0, handler.getEnergyStored());
            capacity += Math.max(0, handler.getMaxEnergyStored());
        }
        if (capacity <= 0L && level.getBlockEntity(pos) instanceof WirelessUser user) {
            stored = Math.max(0, user.getEnergyStored());
            capacity = Math.max(0, user.getMaxEnergyStorage());
        }
        return capacity <= 0L
                ? OptionalDouble.empty()
                : OptionalDouble.of(Math.clamp((double) stored / capacity, 0.0, 1.0));
    }

    public static OptionalDouble entityEnergyFraction(LivingEntity entity) {
        var stored = 0L;
        var capacity = 0L;
        var handlers = new ArrayList<IEnergyStorage>();
        var entityHandler = entity.getCapability(Capabilities.EnergyStorage.ENTITY, null);
        if (entityHandler != null) handlers.add(entityHandler);
        for (var slot : EquippedItemSlots.of(entity)) {
            var stack = slot.get();
            if (stack.getItem() instanceof AcademyEnergyItem energyItem) {
                stored += Math.max(0, energyItem.getEnergyStored(stack));
                capacity += Math.max(0, energyItem.getMaxEnergyStored(stack));
                continue;
            }
            var handler = stack.getCapability(Capabilities.EnergyStorage.ITEM);
            if (handler != null) handlers.add(handler);
        }
        for (var handler : handlers) {
            stored += Math.max(0, handler.getEnergyStored());
            capacity += Math.max(0, handler.getMaxEnergyStored());
        }
        return capacity <= 0L
                ? OptionalDouble.empty()
                : OptionalDouble.of(Math.clamp((double) stored / capacity, 0.0, 1.0));
    }
}
