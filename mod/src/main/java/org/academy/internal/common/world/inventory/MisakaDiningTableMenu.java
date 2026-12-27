package org.academy.internal.common.world.inventory;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.academy.internal.common.world.entity.misaka.MisakaFoodTraits;
import org.academy.internal.common.world.level.block.entity.MisakaDiningTableBlockEntity;

public final class MisakaDiningTableMenu extends AbstractContainerMenu {
    public static final int FOOD_SLOTS = MisakaDiningTableBlockEntity.SLOT_COUNT;
    private final Container table;

    public MisakaDiningTableMenu(int id, Inventory inventory) {
        this(id, inventory, new SimpleContainer(FOOD_SLOTS));
    }

    public MisakaDiningTableMenu(int id, Inventory inventory, Container table) {
        super(MenuTypes.MISAKA_DINING_TABLE.get(), id);
        checkContainerSize(table, FOOD_SLOTS);
        this.table = table;
        for (int i = 0; i < FOOD_SLOTS; ++i) {
            addSlot(new Slot(table, i, 8 + i * 18, 27) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return MisakaFoodTraits.isTower(stack);
                }
            });
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, 8 + column * 18, 84 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, 142));
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        var slot = getSlot(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        var stack = slot.getItem();
        var original = stack.copy();
        boolean moved;
        if (index < FOOD_SLOTS) {
            moved = moveItemStackTo(stack, FOOD_SLOTS, slots.size(), true);
        } else if (MisakaFoodTraits.isTower(stack)) {
            moved = moveItemStackTo(stack, 0, FOOD_SLOTS, false);
        } else if (index < FOOD_SLOTS + 27) {
            moved = moveItemStackTo(stack, FOOD_SLOTS + 27, slots.size(), false);
        } else {
            moved = moveItemStackTo(stack, FOOD_SLOTS, FOOD_SLOTS + 27, false);
        }
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        slot.onTake(player, stack);
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        return table.stillValid(player);
    }
}
