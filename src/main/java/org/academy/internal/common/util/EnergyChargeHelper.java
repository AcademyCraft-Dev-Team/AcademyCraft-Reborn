package org.academy.internal.common.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.item.VanillaContainerWrapper;
import net.neoforged.neoforge.transfer.transaction.Transaction;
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

    public static int charge(@Nullable EnergyHandler handler) {
        return charge(handler, Integer.MAX_VALUE);
    }

    private static int charge(@Nullable EnergyHandler handler, int output) {
        if (handler == null) return 0;
        try (var transaction = Transaction.openRoot()) {
            var inserted = handler.insert(output, transaction);
            if (inserted > 0) transaction.commit();
            return inserted;
        }
    }

    public static boolean chargeItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.getItem() instanceof AcademyEnergyItem energyItem) {
            return energyItem.receiveEnergy(stack, Integer.MAX_VALUE, false) > 0;
        }
        var access = ItemAccess.forStack(stack);
        return charge(access.getCapability(Capabilities.Energy.ITEM)) > 0;
    }

    /**
     * Transfers stored machine energy into an item capability in one server-side operation.
     */
    public static int transferToItem(@Nullable WirelessUser source, ItemStack stack, int maxTransfer) {
        if (source == null || stack.isEmpty() || maxTransfer <= 0) return 0;
        if (stack.getItem() instanceof AcademyEnergyItem energyItem) {
            return transferToAcademyItem(source, stack, energyItem, maxTransfer);
        }
        return transferToEnergyHandler(
                source,
                ItemAccess.forStack(stack).getCapability(Capabilities.Energy.ITEM),
                maxTransfer
        );
    }

    /**
     * Transfers into an actual container slot, preserving item replacements made by NeoForge
     * energy handlers when their data components change.
     */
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
        if (stack.getItem() instanceof AcademyEnergyItem energyItem) {
            var transferred = transferToAcademyItem(source, stack, energyItem, maxTransfer);
            if (transferred > 0) container.setChanged();
            return transferred;
        }
        var access = ItemAccess.forHandlerIndexStrict(VanillaContainerWrapper.of(container), slot);
        return transferToEnergyHandler(
                source,
                access.getCapability(Capabilities.Energy.ITEM),
                maxTransfer
        );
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
            @Nullable EnergyHandler handler,
            int maxTransfer
    ) {
        if (handler == null) return 0;
        var available = source.extractEnergy(maxTransfer, true);
        if (available <= 0) return 0;
        try (var transaction = Transaction.openRoot()) {
            var inserted = handler.insert(available, transaction);
            if (inserted <= 0 || source.extractEnergy(inserted, true) != inserted) return 0;
            var extracted = source.extractEnergy(inserted, false);
            if (extracted != inserted) return 0;
            transaction.commit();
            return inserted;
        }
    }

    public static boolean hasEnergyStorage(ItemStack stack) {
        return !stack.isEmpty() && (stack.getItem() instanceof AcademyEnergyItem
                || ItemAccess.forStack(stack).getCapability(Capabilities.Energy.ITEM) != null);
    }

    public static boolean isEnergyItemFull(ItemStack stack) {
        if (stack.isEmpty()) return true;
        if (stack.getItem() instanceof AcademyEnergyItem energyItem) {
            return energyItem.receiveEnergy(stack, 1, true) <= 0;
        }
        // Probe a writable slot so handlers can replace the item, even during simulation.
        var container = new SimpleContainer(stack.copy());
        var access = ItemAccess.forHandlerIndexStrict(VanillaContainerWrapper.of(container), 0);
        var handler = access.getCapability(Capabilities.Energy.ITEM);
        if (handler == null) return true;
        try (var transaction = Transaction.openRoot()) {
            return handler.insert(stack.getCount(), transaction) <= 0;
        }
    }

    public static boolean chargeEquipment(LivingEntity entity) {
        var charged = false;
        for (var slot : EquippedItemSlots.of(entity)) {
            if (isEnergyItemFull(slot.get())) continue;
            var container = slot.chargingContainer();
            var stack = container.getItem(0);
            var accepted = stack.getItem() instanceof AcademyEnergyItem item
                    ? item.receiveEnergy(stack, Integer.MAX_VALUE, false)
                    : charge(ItemAccess.forHandlerIndex(VanillaContainerWrapper.of(container), 0)
                            .getCapability(Capabilities.Energy.ITEM));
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
        if (charge(level.getCapability(Capabilities.Energy.BLOCK, pos, side), output) > 0) return true;
        if (side == null) {
            for (var direction : Direction.values()) {
                if (charge(level.getCapability(Capabilities.Energy.BLOCK, pos, direction), output) > 0) return true;
            }
        }

        if (level.getBlockEntity(pos) instanceof WirelessUser user) {
            return user.receiveEnergy(output, false) > 0;
        }
        return false;
    }

    /** Checks the same entity and equipment destinations as chargeEntity, without transferring energy. */
    public static boolean hasEntityEnergyStorage(LivingEntity entity) {
        if (entity.getCapability(Capabilities.Energy.ENTITY, null) != null) return true;
        for (var slot : EquippedItemSlots.of(entity)) {
            if (hasEnergyStorage(slot.get())) return true;
        }
        return false;
    }

    public static boolean chargeEntity(LivingEntity entity) {
        var charged = charge(entity.getCapability(Capabilities.Energy.ENTITY, null)) > 0;
        return chargeEquipment(entity) || charged;
    }

    public static boolean hasBlockEnergyStorage(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof WirelessUser) return true;
        for (var side : Direction.values()) {
            if (level.getCapability(Capabilities.Energy.BLOCK, pos, side) != null) return true;
        }
        return false;
    }

    public static OptionalDouble blockEnergyFraction(Level level, BlockPos pos) {
        var stored = 0L;
        var capacity = 0L;
        var seen = Collections.newSetFromMap(
                new IdentityHashMap<EnergyHandler, Boolean>());
        for (var side : Direction.values()) {
            var handler = level.getCapability(Capabilities.Energy.BLOCK, pos, side);
            if (handler == null || !seen.add(handler)) continue;
            stored += Math.max(0, handler.getAmountAsInt());
            capacity += Math.max(0, handler.getCapacityAsInt());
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
        var handlers = new ArrayList<EnergyHandler>();
        var entityHandler = entity.getCapability(Capabilities.Energy.ENTITY, null);
        if (entityHandler != null) handlers.add(entityHandler);
        for (var slot : EquippedItemSlots.of(entity)) {
            var stack = slot.get();
            if (stack.getItem() instanceof AcademyEnergyItem energyItem) {
                stored += Math.max(0, energyItem.getEnergyStored(stack));
                capacity += Math.max(0, energyItem.getMaxEnergyStored(stack));
                continue;
            }
            var handler = ItemAccess.forStack(stack).getCapability(Capabilities.Energy.ITEM);
            if (handler != null) handlers.add(handler);
        }
        for (var handler : handlers) {
            stored += Math.max(0, handler.getAmountAsInt());
            capacity += Math.max(0, handler.getCapacityAsInt());
        }
        return capacity <= 0L
                ? OptionalDouble.empty()
                : OptionalDouble.of(Math.clamp((double) stored / capacity, 0.0, 1.0));
    }
}
