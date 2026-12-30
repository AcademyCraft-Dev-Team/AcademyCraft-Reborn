package org.academy.internal.server.time;

import com.mojang.datafixers.util.Pair;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

final class TemporalEquipmentFrame {
    private static final int PLAYER_SLOTS = Inventory.SLOT_OFFHAND + 1;
    private static final EquipmentSlot[] EQUIPMENT = { EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD };

    private final ItemStack[] slots;
    private final int selected;

    private TemporalEquipmentFrame(ItemStack[] slots, int selected) {
        this.slots = slots;
        this.selected = selected;
    }

    static @Nullable TemporalEquipmentFrame capture(LivingEntity entity, @Nullable TemporalEquipmentFrame previous) {
        if (unavailable(entity)) return null;
        int size = entity instanceof Player ? PLAYER_SLOTS : EQUIPMENT.length;
        int selected = selection(entity);
        var slots = previous == null ? new ItemStack[size] : previous.slots;
        for (int i = 0; i < size; i++) {
            var stack = read(entity, i);
            if (slots[i] != null && ItemStack.matches(stack, slots[i])) continue;
            if (previous != null && slots == previous.slots) slots = slots.clone();
            slots[i] = stack.copy();
        }
        if (previous != null && selected == previous.selected && slots == previous.slots) return previous;
        return new TemporalEquipmentFrame(slots, selected);
    }

    boolean restore(LivingEntity entity) {
        if (unavailable(entity)) return false;
        boolean rearranged = false;
        for (int i = 0; i < slots.length; i++) {
            if (!ItemStack.matches(read(entity, i), slots[i])) {
                rearranged = true;
                break;
            }
        }
        boolean switchHand = selected != selection(entity);
        if (!rearranged && !switchHand) return true;
        if (entity.isUsingItem()) return false;
        if (rearranged) {
            var reordered = permutation(entity);
            if (reordered == null) return false;
            for (int i = 0; i < slots.length; i++) {
                if (entity instanceof Player player) player.getInventory().setItem(i, reordered[i]);
                else entity.setItemSlot(EQUIPMENT[i], reordered[i]);
            }
        }
        if (entity instanceof ServerPlayer player) {
            var inventory = player.getInventory();
            inventory.selected = selected;
            inventory.setChanged();
            if (rearranged) player.inventoryMenu.sendAllDataToRemote();
            if (switchHand && player.connection != null) player.connection.send(new ClientboundSetCarriedItemPacket(selected));
        }
        syncEquipment(entity);
        return true;
    }

    private ItemStack @Nullable [] permutation(LivingEntity entity) {
        var available = new ItemStack[slots.length];
        var result = new ItemStack[slots.length];
        for (int i = 0; i < slots.length; i++) available[i] = read(entity, i);
        for (int i = 0; i < slots.length; i++) {
            for (int j = 0; j < slots.length; j++) {
                if (available[j] == null || !ItemStack.matches(available[j], slots[i])) continue;
                result[i] = available[j];
                available[j] = null;
                break;
            }
            if (result[i] == null) return null;
            if (entity instanceof Player player && i >= Inventory.INVENTORY_SIZE && i < Inventory.SLOT_OFFHAND) {
                var menu = player.inventoryMenu;
                var index = menu.findSlot(player.getInventory(), i);
                if (index.isEmpty()) return null;
                var slot = menu.getSlot(index.getAsInt());
                if (ItemStack.matches(slot.getItem(), result[i])) continue;
                if (!slot.mayPickup(player) || !result[i].isEmpty() && !slot.mayPlace(result[i])) return null;
            }
        }
        return result;
    }

    private static boolean unavailable(LivingEntity entity) {
        if (!((TemporalEquipmentSync) entity).academy$hasStandardEquipment()) return true;
        if (!(entity instanceof Player)) return false;
        return !(entity instanceof ServerPlayer player) || player.getInventory().getClass() != Inventory.class
                || player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()
                || !player.inventoryMenu.getCraftSlots().isEmpty();
    }

    private static int selection(LivingEntity entity) {
        return entity instanceof Player player ? player.getInventory().selected : -1;
    }

    private static ItemStack read(LivingEntity entity, int index) {
        return entity instanceof Player player ? player.getInventory().getItem(index) : entity.getItemBySlot(EQUIPMENT[index]);
    }

    private static void syncEquipment(LivingEntity entity) {
        var slots = Arrays.stream(EquipmentSlot.values()).map(slot -> Pair.of(slot, entity.getItemBySlot(slot).copy())).toList();
        ((TemporalEquipmentSync) entity).academy$markEquipmentReplayed();
        ((ServerLevel) entity.level()).getChunkSource().broadcast(entity,
                new ClientboundSetEquipmentPacket(entity.getId(), slots));
    }
}
