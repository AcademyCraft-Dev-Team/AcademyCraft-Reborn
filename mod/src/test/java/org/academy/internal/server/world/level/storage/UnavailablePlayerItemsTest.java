package org.academy.internal.server.world.level.storage;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnavailablePlayerItemsTest {
    @Test
    void restoresOriginalStacksOnlyWhenTheirSlotsAreFree() {
        var player = new CompoundTag();
        var equipment = new CompoundTag();
        var stack = new CompoundTag();
        stack.putString("id", "academy:missing");
        stack.putByte("Slot", (byte) 3);
        var inventory = new ListTag();
        inventory.add(stack.copy());
        equipment.put("head", stack.copy());
        player.put("Inventory", inventory);
        player.put("EnderItems", inventory.copy());
        player.put("equipment", equipment);
        UnavailablePlayerItems.reconcile(player, item -> true);
        UnavailablePlayerItems.reconcile(player, item -> true);
        assertTrue(inventory.isEmpty());
        assertTrue(equipment.isEmpty());
        var occupied = stack.copy();
        occupied.putString("id", "minecraft:stone");
        inventory.add(occupied);
        equipment.put("head", occupied.copy());
        UnavailablePlayerItems.reconcile(player, item -> false);
        assertEquals(occupied, inventory.getFirst());
        assertEquals(occupied, equipment.get("head"));
        assertEquals(stack, player.getListOrEmpty("EnderItems").getFirst());
        inventory.clear();
        equipment.remove("head");
        UnavailablePlayerItems.reconcile(player, item -> false);
        UnavailablePlayerItems.reconcile(player, item -> false);
        assertEquals(stack, equipment.get("head"));
        assertEquals(1, inventory.size());
        assertEquals(stack, inventory.getFirst());
    }
}
