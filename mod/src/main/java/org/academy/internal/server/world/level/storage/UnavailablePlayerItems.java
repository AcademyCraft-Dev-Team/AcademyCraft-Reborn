package org.academy.internal.server.world.level.storage;

import net.minecraft.nbt.Tag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import org.academy.AcademyCraft;

import java.util.Set;
import java.util.function.Predicate;

public final class UnavailablePlayerItems {
    static final String KEY = "academy:unavailable_items";

    private UnavailablePlayerItems() {
    }

    public static void reconcile(CompoundTag player) {
        reconcile(player, UnavailablePlayerItems::missing);
    }

    private static boolean missing(CompoundTag stack) {
        var item = ResourceLocation.tryParse(stack.getString("id"));
        if (item != null && item.getNamespace().equals(AcademyCraft.MOD_ID)
                && !BuiltInRegistries.ITEM.containsKey(item)) return true;
        for (var key : stack.getCompound("components").getAllKeys()) {
            var id = ResourceLocation.tryParse(key.startsWith("!") ? key.substring(1) : key);
            if (id != null && id.getNamespace().equals(AcademyCraft.MOD_ID)
                    && !BuiltInRegistries.DATA_COMPONENT_TYPE.containsKey(id)) return true;
        }
        return false;
    }

    static void reconcile(CompoundTag player, Predicate<CompoundTag> missing) {
        var neo = player.getCompound("NeoForgeData");
        var persistent = neo.getCompound(Player.PERSISTED_NBT_TAG);
        var retained = persistent.getCompound(KEY);
        for (var name : Set.of("Inventory", "EnderItems")) {
            var slots = player.getList(name, net.minecraft.nbt.Tag.TAG_COMPOUND);
            var pending = retained.getList(name, Tag.TAG_COMPOUND);
            var remaining = new ListTag();
            for (var entry : pending) {
                if (!(entry instanceof CompoundTag stack) || missing.test(stack)
                        || slots.stream().anyMatch(tag -> tag instanceof CompoundTag current
                        && current.getByte("Slot") == stack.getByte("Slot"))) {
                    remaining.add(entry);
                } else {
                    slots.add(stack);
                }
            }
            slots.removeIf(tag -> {
                if (!(tag instanceof CompoundTag stack) || !missing.test(stack)) return false;
                remaining.add(stack);
                return true;
            });
            if (!slots.isEmpty()) player.put(name, slots);
            if (remaining.isEmpty()) retained.remove(name);
            else retained.put(name, remaining);
        }

        var equipment = player.getCompound("equipment");
        var pending = retained.getCompound("equipment");
        for (var slot : Set.copyOf(equipment.getAllKeys())) {
            if (equipment.get(slot) instanceof CompoundTag stack && missing.test(stack)) {
                var queue = pending.getList(slot, Tag.TAG_COMPOUND);
                queue.add(stack);
                pending.put(slot, queue);
                equipment.remove(slot);
            }
        }
        for (var slot : Set.copyOf(pending.getAllKeys())) {
            if (equipment.contains(slot)) continue;
            var queue = pending.getList(slot, Tag.TAG_COMPOUND);
            if (!queue.isEmpty() && queue.getFirst() instanceof CompoundTag stack && !missing.test(stack)) {
                equipment.put(slot, stack);
                queue.removeFirst();
                if (queue.isEmpty()) pending.remove(slot);
            }
        }
        if (!equipment.isEmpty()) player.put("equipment", equipment);
        if (pending.isEmpty()) retained.remove("equipment");
        else retained.put("equipment", pending);
        if (retained.isEmpty()) {
            persistent.remove(KEY);
        } else {
            persistent.put(KEY, retained);
            neo.put(Player.PERSISTED_NBT_TAG, persistent);
            player.put("NeoForgeData", neo);
        }
    }
}
