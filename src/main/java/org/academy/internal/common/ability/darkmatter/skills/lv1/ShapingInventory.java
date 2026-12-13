package org.academy.internal.common.ability.darkmatter.skills.lv1;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping.Result;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.BooleanSupplier;

final class ShapingInventory {
    private ShapingInventory() {}

    static Result deliver(Inventory inventory, List<ItemStack> outputs, int batches,
                          boolean liquid, BooleanSupplier pay) {
        var storage = inventory.getNonEquipmentItems();
        var buckets = new LinkedHashMap<ItemStack, Integer>();
        int freedSlots = 0;
        if (liquid) {
            var emptyBucket = new ItemStack(Items.BUCKET);
            var candidates = storage.stream().filter(stack -> ItemStack.isSameItemSameComponents(stack, emptyBucket));
            // For a batch, spend smaller stacks first to make room for the filled buckets.
            if (batches > 1) candidates = candidates.sorted(Comparator.comparingInt(ItemStack::getCount));
            int remaining = batches;
            for (var stack : candidates.toList()) {
                int used = Math.min(remaining, stack.getCount());
                buckets.put(stack, used);
                if (used == stack.getCount()) freedSlots++;
                remaining -= used;
                if (remaining == 0) break;
            }
            if (remaining != 0) return Result.MISSING_BUCKET;
        }
        // Single casts retain vanilla's overflow behavior. A batch must fit in its entirety.
        if (batches > 1 && !fits(inventory, outputs, batches, freedSlots)) return Result.INVENTORY_FULL;
        if (!pay.getAsBoolean()) return Result.INSUFFICIENT_MP;
        buckets.forEach(ItemStack::shrink);
        for (var output : outputs) {
            inventory.placeItemBackInInventory(output.copyWithCount(output.getCount() * batches));
        }
        return Result.SHAPED;
    }

    private static boolean fits(Inventory inventory, List<ItemStack> outputs, int batches, int freedSlots) {
        var storage = inventory.getNonEquipmentItems();
        long slots = freedSlots + storage.stream().filter(ItemStack::isEmpty).count();
        // Shapes yield distinct item types (one item or the four different armor pieces).
        for (var output : outputs) {
            int needed = output.getCount() * batches;
            int limit = inventory.getMaxStackSize(output);
            if (output.isStackable()) {
                for (var stack : storage) needed -= room(stack, output, limit);
                needed -= room(inventory.getItem(Inventory.SLOT_OFFHAND), output, limit);
            }
            if (needed > 0) slots -= Math.ceilDiv(needed, limit);
            if (slots < 0) return false;
        }
        return true;
    }

    private static int room(ItemStack stack, ItemStack output, int limit) {
        return stack.isStackable() && ItemStack.isSameItemSameComponents(stack, output)
                ? Math.max(0, limit - stack.getCount()) : 0;
    }
}
