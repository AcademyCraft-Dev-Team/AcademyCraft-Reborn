package org.academy.api.common.misaka;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import org.academy.internal.common.world.item.MisakaEquipmentItem;
import top.theillusivec4.curios.api.CuriosApi;

/** Resolves one functional instance per kind, armor before accessories, excluding cosmetic slots. */
public final class MisakaEquipmentSlots {
    private MisakaEquipmentSlots() {
    }

    public static ItemStack equipped(LivingEntity entity, MisakaEquipmentItem.Kind kind) {
        var armor = entity.getItemBySlot(kind.armorSlot);
        if (matches(armor, kind)) return armor;
        if (!ModList.get().isLoaded("curios")) return ItemStack.EMPTY;
        return CuriosApi.getCuriosInventory(entity)
                .map(handler -> {
                    var slot = handler.getStacksHandler(kind.curioSlot).orElse(null);
                    if (slot == null) return ItemStack.EMPTY;
                    var stacks = slot.getStacks();
                    for (int index = 0; index < stacks.getSlots(); index++) {
                        var stack = stacks.getStackInSlot(index);
                        if (handler.isSlotActive(kind.curioSlot, index) && matches(stack, kind)) return stack;
                    }
                    return ItemStack.EMPTY;
                }).orElse(ItemStack.EMPTY);
    }

    private static boolean matches(ItemStack stack, MisakaEquipmentItem.Kind kind) {
        return stack.getItem() instanceof MisakaEquipmentItem item && item.kind() == kind;
    }
}
