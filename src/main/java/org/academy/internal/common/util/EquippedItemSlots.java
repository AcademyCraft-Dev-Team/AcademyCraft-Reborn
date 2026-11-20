package org.academy.internal.common.util;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import top.theillusivec4.curios.api.CuriosApi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class EquippedItemSlots {
    private static final EquipmentSlot[] VANILLA = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND
    };

    private EquippedItemSlots() {
    }

    /** Live equipment slots, excluding cosmetic Curios slots and duplicate references. */
    public static List<Slot> of(LivingEntity entity) {
        var slots = new ArrayList<Slot>();
        Set<ItemStack> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var equipment : VANILLA) {
            add(slots, seen, new Slot(equipment.getName(), false, () -> entity.getItemBySlot(equipment),
                    stack -> entity.setItemSlot(equipment, stack)));
        }
        if (ModList.get().isLoaded("curios")) {
            CuriosApi.getCuriosInventory(entity).ifPresent(inventory -> {
                for (var entry : inventory.getCurios().entrySet()) {
                    var name = entry.getKey();
                    var stacks = entry.getValue().getStacks();
                    for (int index = 0; index < stacks.getSlots(); index++) {
                        int slot = index;
                        add(slots, seen, new Slot("curios." + name + "." + slot, true,
                                () -> stacks.getStackInSlot(slot),
                                stack -> inventory.setEquippedCurio(name, slot, stack)));
                    }
                }
            });
        }
        return slots;
    }

    private static void add(List<Slot> slots, Set<ItemStack> seen, Slot slot) {
        var stack = slot.get();
        if (!stack.isEmpty() && seen.add(stack)) slots.add(slot);
    }

    public record Slot(String name, boolean copyOnWrite, Supplier<ItemStack> getter, Consumer<ItemStack> setter) {
        public ItemStack get() {
            return getter.get();
        }

        public void set(ItemStack stack) {
            setter.accept(stack);
        }

        public SimpleContainer chargingContainer() {
            var stack = get();
            return new SimpleContainer(copyOnWrite ? stack.copy() : stack);
        }
    }
}
