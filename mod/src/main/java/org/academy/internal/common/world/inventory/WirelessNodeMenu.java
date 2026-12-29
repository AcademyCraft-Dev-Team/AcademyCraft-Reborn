package org.academy.internal.common.world.inventory;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.academy.internal.common.util.EnergyChargeHelper;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity;

public final class WirelessNodeMenu extends EnergyMenu {
    public final ContainerLevelAccess access;
    public final Container container;
    private final Player viewer;

    public WirelessNodeMenu(int containerId, Inventory playerInventory, ContainerLevelAccess levelAccess, Container nodeContainer) {
        super(MenuTypes.NODE.get(), containerId, nodeContainer);
        access = levelAccess;
        container = nodeContainer;
        viewer = playerInventory.player;
        syncPermission();

        for (int i = 0; i < 2; i++) {
            addSlot(new Slot(nodeContainer, i, 44, -11 + i * 70) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return EnergyChargeHelper.hasEnergyStorage(stack);
                }
            });
        }

        for (var i = 0; i < 3; ++i) {
            for (var j = 0; j < 9; ++j) {
                addSlot(new Slot(playerInventory, j + i * 9 + 9, 8 + j * 18, 84 + i * 18));
            }
        }

        for (var k = 0; k < 9; ++k) {
            addSlot(new Slot(playerInventory, k, 8 + k * 18, 142));
        }
    }

    @Override
    public void broadcastChanges() {
        syncPermission();
        super.broadcastChanges();
    }

    private boolean canConfigure(Player player) {
        return container instanceof WirelessNodeBlockEntity node
                && (node.getOwnerUuid() == null || node.isOwner(player));
    }

    private void syncPermission() {
        if (viewer instanceof ServerPlayer) energy.setEditable(canConfigure(viewer));
    }

    public boolean canEditFaces() {
        return energy.canEditFaces();
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        var sides = Direction.values();
        if (id < 0 || id >= sides.length || player != viewer || !(player instanceof ServerPlayer)
                || !stillValid(player) || !canConfigure(player) || !(container instanceof WirelessNodeBlockEntity node)) {
            return false;
        }
        var side = sides[id];
        node.setFaceMode(side, node.faceMode(side).next());
        return true;
    }

    public WirelessNodeMenu(int id, Inventory playerInventory) {
        this(id, playerInventory, ContainerLevelAccess.NULL, new SimpleContainer(2));
    }

    public ItemStack quickMoveStack(Player pPlayer, int index) {
        var itemstack = ItemStack.EMPTY;
        var slot = slots.get(index);
        if (slot.hasItem()) {
            var itemStack = slot.getItem();
            itemstack = itemStack.copy();
            if (index < 2) {
                if (!moveItemStackTo(itemStack, 2, slots.size(), true)) {
                    return ItemStack.EMPTY;
                }
            } else if (!moveItemStackTo(itemStack, 0, 2, false)) {
                return ItemStack.EMPTY;
            }

            if (itemStack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
        }

        return itemstack;
    }

    @Override
    public boolean stillValid(Player player) {
        return container.stillValid(player);
    }
}
