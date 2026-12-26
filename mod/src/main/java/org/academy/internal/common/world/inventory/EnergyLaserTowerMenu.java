package org.academy.internal.common.world.inventory;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.common.world.level.block.entity.EnergyLaserTowerBlockEntity;
import org.jspecify.annotations.Nullable;

public final class EnergyLaserTowerMenu extends AbstractContainerMenu {
    public final ContainerLevelAccess access;
    public final @Nullable EnergyLaserTowerBlockEntity blockEntity;
    private final ContainerData viewerData = OwnedDeviceViewerData.create();

    public EnergyLaserTowerMenu(
            int containerId,
            Inventory playerInventory,
            ContainerLevelAccess access,
            EnergyLaserTowerBlockEntity blockEntity
    ) {
        super(MenuTypes.ENERGY_LASER_TOWER.get(), containerId);
        this.access = access;
        this.blockEntity = blockEntity;
        OwnedDeviceViewerData.sync(viewerData, blockEntity, playerInventory.player);
        addStandardInventorySlots(playerInventory, 8, 84);
        addDataSlots(viewerData);
    }

    public EnergyLaserTowerMenu(int id, Inventory playerInventory) {
        super(MenuTypes.ENERGY_LASER_TOWER.get(), id);
        this.access = ContainerLevelAccess.NULL;
        this.blockEntity = null;
        addStandardInventorySlots(playerInventory, 8, 84);
        addDataSlots(viewerData);
    }

    public boolean viewerIsOwner() {
        return OwnedDeviceViewerData.isOwner(viewerData);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        OwnedDeviceViewerData.sync(viewerData, blockEntity, player);
        return stillValid(access, player, Blocks.ENERGY_LASER_TOWER.get());
    }
}
