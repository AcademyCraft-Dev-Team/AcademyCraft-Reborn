package org.academy.internal.common.world.inventory;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import org.academy.api.server.util.ServerPlayerUtil;

public abstract class EnergyMenu extends AbstractContainerMenu implements ServerPlayerUtil.OpeningData {
    public final EnergyMenuData energy;

    protected EnergyMenu(MenuType<?> type, int containerId, Container device) {
        super(type, containerId);
        energy = new EnergyMenuData(device);
        addDataSlots(energy);
    }

    @Override
    public void broadcastChanges() {
        energy.sample();
        super.broadcastChanges();
    }

    @Override
    public void writeOpeningData(FriendlyByteBuf buffer) {
        for (int i = 0; i < energy.getCount(); i++) buffer.writeShort(energy.get(i));
    }

    public void readOpeningData(FriendlyByteBuf buffer) {
        for (int i = 0; i < energy.getCount(); i++) energy.set(i, buffer.readUnsignedShort());
    }
}
