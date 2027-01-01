package org.academy.internal.common.time;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.academy.internal.common.world.item.Items;

public final class ControlTerminalImmunity {
    private ControlTerminalImmunity() {
    }

    public static boolean carriesTerminal(Entity entity) {
        if (entity instanceof ItemEntity item) return item.getItem().is(Items.ACADEMY_CONTROL_TERMINAL);
        if (entity instanceof Player player) {
            var inventory = player.getInventory();
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                if (inventory.getItem(slot).is(Items.ACADEMY_CONTROL_TERMINAL)) return true;
            }
        }
        if (entity instanceof LivingEntity living) {
            for (var slot : EquipmentSlot.values()) {
                if (living.getItemBySlot(slot).is(Items.ACADEMY_CONTROL_TERMINAL)) return true;
            }
        }
        return false;
    }
}
