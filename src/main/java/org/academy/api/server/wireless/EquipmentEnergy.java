package org.academy.api.server.wireless;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import org.academy.api.common.energy.AcademyEnergyItem;
import org.academy.api.common.wireless.WirelessUser;
import org.academy.internal.common.util.EnergyChargeHelper;
import top.theillusivec4.curios.api.CuriosApi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Energy-bearing equipment access shared by wireless charging and future equipment consumers. */
public final class EquipmentEnergy {
    private static final EquipmentSlot[] EQUIPMENT = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND
    };

    private EquipmentEnergy() {
    }

    public record StoredEnergy(String slot, String nameKey, int stored, int capacity) {
    }

    public static List<StoredEnergy> snapshot(LivingEntity subject) {
        var result = new ArrayList<StoredEnergy>();
        for (var slot : slots(subject)) {
            var stack = slot.get.get();
            if (stack.getItem() instanceof AcademyEnergyItem item) {
                result.add(new StoredEnergy(slot.name, stack.getItem().getDescriptionId(),
                        item.getEnergyStored(stack), item.getMaxEnergyStored(stack)));
            } else {
                var handler = ItemAccess.forStack(stack).getCapability(Capabilities.Energy.ITEM);
                if (handler != null) {
                    result.add(new StoredEnergy(slot.name, stack.getItem().getDescriptionId(),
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
        targets.removeIf(slot -> EnergyChargeHelper.isEnergyItemFull(slot.get.get()));
        if (targets.isEmpty()) return 0;
        Collections.rotate(targets, Math.floorMod(subject.tickCount, targets.size()));
        int remaining = limit;
        for (int index = 0; index < targets.size() && remaining > 0; index++) {
            var slot = targets.get(index);
            int share = Math.max(1, remaining / (targets.size() - index));
            var container = new SimpleContainer(slot.get.get());
            int moved = EnergyChargeHelper.transferToItem(source, container, 0, share);
            if (moved > 0) {
                slot.set.accept(container.getItem(0));
                remaining -= moved;
            }
        }
        return limit - remaining;
    }

    private static List<EnergySlot> slots(LivingEntity subject) {
        var result = new ArrayList<EnergySlot>();
        Set<ItemStack> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var equipment : EQUIPMENT) {
            add(result, seen, equipment.getName(), () -> subject.getItemBySlot(equipment),
                    stack -> subject.setItemSlot(equipment, stack));
        }
        if (subject instanceof Player player) {
            var inventory = player.getInventory();
            for (int index = 0; index < inventory.getContainerSize(); index++) {
                final int slot = index;
                add(result, seen, "inventory." + slot, () -> inventory.getItem(slot), stack -> {
                    inventory.setItem(slot, stack);
                    inventory.setChanged();
                });
            }
            if (ModList.get().isLoaded("curios")) {
                addCurios(player, result, seen);
            }
        }
        return result;
    }

    private static void addCurios(Player player, List<EnergySlot> slots, Set<ItemStack> seen) {
        CuriosApi.getCuriosInventory(player).ifPresent(handler -> {
            for (var entry : handler.getCurios().entrySet()) {
                var stacks = entry.getValue().getStacks();
                for (int index = 0; index < stacks.getSlots(); index++) {
                    final int slot = index;
                    add(slots, seen, "curios." + entry.getKey() + "." + slot,
                            () -> stacks.getStackInSlot(slot), stack -> stacks.setStackInSlot(slot, stack));
                }
            }
        });
    }

    private static void add(List<EnergySlot> slots, Set<ItemStack> seen, String name,
                            Supplier<ItemStack> get, Consumer<ItemStack> set) {
        var stack = get.get();
        if (!stack.isEmpty() && seen.add(stack) && EnergyChargeHelper.hasEnergyStorage(stack)) {
            slots.add(new EnergySlot(name, get, set));
        }
    }

    private record EnergySlot(String name, Supplier<ItemStack> get, Consumer<ItemStack> set) {
    }
}
