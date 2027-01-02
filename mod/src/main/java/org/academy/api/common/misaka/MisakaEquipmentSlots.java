package org.academy.api.common.misaka;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import top.theillusivec4.curios.api.CuriosApi;

public final class MisakaEquipmentSlots {
    private MisakaEquipmentSlots() {
    }

    public static ItemStack equipped(LivingEntity entity, Kind kind) {
        var armor = entity.getItemBySlot(kind.armorSlot());
        if (kind.matches(armor)) return armor;
        if (!ModList.get().isLoaded("curios")) return ItemStack.EMPTY;
        return CuriosApi.getCuriosInventory(entity)
                .map(handler -> {
                    var slot = handler.getStacksHandler(kind.curioSlot()).orElse(null);
                    if (slot == null) return ItemStack.EMPTY;
                    var stacks = slot.getStacks();
                    for (int index = 0; index < stacks.getSlots(); index++) {
                        var stack = stacks.getStackInSlot(index);
                        if (handler.isSlotActive(kind.curioSlot(), index) && kind.matches(stack)) return stack;
                    }
                    return ItemStack.EMPTY;
                }).orElse(ItemStack.EMPTY);
    }

    public interface Kind {
        EquipmentSlot armorSlot();

        String curioSlot();

        boolean matches(ItemStack stack);
    }

}
