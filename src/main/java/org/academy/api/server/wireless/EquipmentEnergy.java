package org.academy.api.server.wireless;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import org.academy.api.common.energy.AcademyEnergyItem;
import org.academy.api.common.wireless.WirelessUser;
import org.academy.internal.common.util.EnergyChargeHelper;
import org.academy.internal.common.util.EquippedItemSlots;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;

/** Energy-bearing equipment access shared by wireless charging and future equipment consumers. */
public final class EquipmentEnergy {
    private EquipmentEnergy() {
    }

    public record StoredEnergy(String slot, String nameKey, int stored, int capacity) {
    }

    public static List<StoredEnergy> snapshot(LivingEntity subject) {
        var result = new ArrayList<StoredEnergy>();
        for (var slot : slots(subject)) {
            var stack = slot.get();
            if (stack.getItem() instanceof AcademyEnergyItem item) {
                result.add(new StoredEnergy(slot.name(), stack.getItem().getDescriptionId(),
                        item.getEnergyStored(stack), item.getMaxEnergyStored(stack)));
            } else {
                var handler = ItemAccess.forStack(stack).getCapability(Capabilities.Energy.ITEM);
                if (handler != null) {
                    result.add(new StoredEnergy(slot.name(), stack.getItem().getDescriptionId(),
                            handler.getAmountAsInt(), handler.getCapacityAsInt()));
                }
            }
        }
        return List.copyOf(result);
    }

    /** Charges actual slots, including replacements produced by platform energy capabilities. */
    public static int charge(LivingEntity subject, WirelessUser source, int limit) {
        if (subject.level().isClientSide() || limit <= 0) return 0;
        var targets = slots(subject);
        targets.removeIf(slot -> EnergyChargeHelper.isEnergyItemFull(slot.get()));
        if (targets.isEmpty()) return 0;
        Collections.rotate(targets, Math.floorMod(subject.tickCount, targets.size()));
        int remaining = limit;
        for (int index = 0; index < targets.size() && remaining > 0; index++) {
            var slot = targets.get(index);
            int share = Math.max(1, remaining / (targets.size() - index));
            var container = slot.chargingContainer();
            int moved = EnergyChargeHelper.transferToItem(source, container, 0, share);
            if (moved > 0) {
                slot.set(container.getItem(0));
                remaining -= moved;
            }
        }
        return limit - remaining;
    }

    private static List<EquippedItemSlots.Slot> slots(LivingEntity subject) {
        var result = EquippedItemSlots.of(subject);
        var seen = Collections.newSetFromMap(new IdentityHashMap<ItemStack, Boolean>());
        for (var slot : result) seen.add(slot.get());
        if (subject instanceof Player player) {
            var inventory = player.getInventory();
            for (int index = 0; index < inventory.getContainerSize(); index++) {
                final int slot = index;
                var item = inventory.getItem(slot);
                if (!item.isEmpty() && seen.add(item)) {
                    result.add(new EquippedItemSlots.Slot("inventory." + slot, false, () -> inventory.getItem(slot), stack -> {
                        inventory.setItem(slot, stack);
                        inventory.setChanged();
                    }));
                }
            }
        }
        result.removeIf(slot -> !EnergyChargeHelper.hasEnergyStorage(slot.get()));
        return result;
    }
}
