package org.academy.internal.common.structure.space;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

public final class NativeStructureChestMenu extends ChestMenu {
    private final NativeStructureChestSessions.Session session;
    private boolean removed;
    private boolean dispatchingQuickMove;
    private boolean movingItems;
    private boolean forceResync;

    NativeStructureChestMenu(int containerId, Inventory inventory, NativeStructureChestSessions.Session session) {
        super(MenuType.GENERIC_9x3, containerId, inventory, session.chest, 3);
        this.session = session;
    }

    @Override
    public boolean stillValid(Player player) {
        return player == session.player && session.canRead();
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player player) {
        session.mutate(player, () -> {
            dispatchingQuickMove = input == ContainerInput.QUICK_MOVE;
            try {
                super.clicked(slot, button, input, player);
                return Boolean.TRUE;
            } finally {
                dispatchingQuickMove = false;
            }
        }, Boolean.FALSE);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (player != session.player || movingItems || index < 0 || index >= slots.size()) return ItemStack.EMPTY;

        if (dispatchingQuickMove) return moveStack(player, index);
        return session.mutate(player, () -> moveStack(player, index), ItemStack.EMPTY);
    }

    @Override
    public void setSelectedBundleItemIndex(int slotIndex, int selectedItemIndex) {

        session.mutate(session.player, () -> {
            super.setSelectedBundleItemIndex(slotIndex, selectedItemIndex);
            return Boolean.TRUE;
        }, Boolean.FALSE);
    }

    private ItemStack moveStack(Player player, int index) {
        movingItems = true;
        try {
            return super.quickMoveStack(player, index);
        } finally {
            movingItems = false;
        }
    }

    void requestResync() {
        forceResync = true;
    }

    public boolean deferCloseIfMutating() {
        return session.deferCloseIfMutating();
    }

    @Override
    public void broadcastChanges() {

        session.read(() -> {
            if (forceResync) {

                forceResync = false;
                super.broadcastFullState();
            } else {
                super.broadcastChanges();
            }
        });
    }

    @Override
    public void broadcastFullState() {
        session.read(() -> {
            forceResync = false;
            super.broadcastFullState();
        });
    }

    @Override
    public void sendAllDataToRemote() {

        session.read(super::sendAllDataToRemote);
    }

    @Override
    public void removed(Player player) {
        if (removed || session.deferCloseIfMutating()) return;
        removed = true;
        session.beginRemoval();
        try {

            super.removed(player);
        } finally {
            session.finishRemoval();
        }
    }
}
