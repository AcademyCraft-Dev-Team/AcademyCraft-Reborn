package org.academy.internal.common.ability.mentalout.control;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import org.academy.api.common.entitycontrol.WorkBudget;
import org.jspecify.annotations.Nullable;

import java.util.function.ToIntFunction;

final class CommandedSupplies {
    private CommandedSupplies() {
    }

    static @Nullable Container containerAt(ServerLevel level, BlockPos pos) {
        return HopperBlockEntity.getContainerOrHandlerAt(level, pos, null).container();
    }

    static ItemStack take(ServerLevel level, BlockPos pos, WorkBudget budget, ToIntFunction<ItemStack> priority) {
        var container = containerAt(level, pos);
        int bestPriority = 0;
        int bestSlot = -1;
        ItemEntity bestItem = null;
        if (container != null) {
            for (int slot = 0; slot < container.getContainerSize() && budget.spend(WorkBudget.Operation.SLOT); slot++) {
                var stack = container.getItem(slot);
                int rank = stack.isEmpty() ? 0 : priority.applyAsInt(stack);
                if (rank > bestPriority) {
                    bestPriority = rank;
                    bestSlot = slot;
                }
            }
        }
        for (var item : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos), ItemEntity::isAlive)) {
            if (!budget.spend(WorkBudget.Operation.SLOT)) break;
            var stack = item.getItem();
            int rank = stack.isEmpty() ? 0 : priority.applyAsInt(stack);
            if (rank > bestPriority) {
                bestPriority = rank;
                bestItem = item;
            }
        }
        if (bestPriority == 0 || !budget.spend(WorkBudget.Operation.TRANSFER)) return ItemStack.EMPTY;
        if (bestItem != null) {
            var stack = bestItem.getItem();
            var taken = stack.split(1);
            if (stack.isEmpty()) bestItem.discard();
            else bestItem.setItem(stack);
            return taken;
        }
        var taken = container.removeItem(bestSlot, 1);
        container.setChanged();
        return taken;
    }

    static int equipmentPriority(Mob mob, ItemStack stack, boolean automatic) {
        var slot = mob.getEquipmentSlotForItem(stack);
        if (!mob.canUseSlot(slot)) return 0;
        if (slot.isArmor()) return 1;
        if (slot != EquipmentSlot.MAINHAND) return 0;
        if (stack.is(ItemTags.PICKAXES)) return 4;
        if (stack.is(ItemTags.SWORDS)) return 3;
        if (!automatic && (stack.has(DataComponents.WEAPON) || stack.has(DataComponents.PIERCING_WEAPON)
                || stack.has(DataComponents.KINETIC_WEAPON)
                || stack.getItem() instanceof ProjectileWeaponItem)) return 2;
        return 0;
    }
}
