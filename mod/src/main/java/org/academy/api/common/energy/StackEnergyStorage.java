package org.academy.api.common.energy;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.energy.ComponentEnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;

public final class StackEnergyStorage implements IEnergyStorage {
    private final ItemStack stack;
    private final ComponentEnergyStorage unit;

    public StackEnergyStorage(ItemStack stack, DataComponentType<Integer> component, int capacity, int receive, int extract) {
        this.stack = stack;
        unit = new ComponentEnergyStorage(stack, component, capacity, receive, extract);
    }

    @Override
    public int receiveEnergy(int amount, boolean simulate) {
        int count = stack.getCount();
        return count <= 0 || amount <= 0 ? 0 : unit.receiveEnergy(amount / count, simulate) * count;
    }

    @Override
    public int extractEnergy(int amount, boolean simulate) {
        int count = stack.getCount();
        return count <= 0 || amount <= 0 ? 0 : unit.extractEnergy(amount / count, simulate) * count;
    }

    @Override
    public int getEnergyStored() {
        return Math.clamp((long) unit.getEnergyStored() * stack.getCount(), 0, Integer.MAX_VALUE);
    }

    @Override
    public int getMaxEnergyStored() {
        return Math.clamp((long) unit.getMaxEnergyStored() * stack.getCount(), 0, Integer.MAX_VALUE);
    }

    @Override
    public boolean canReceive() {
        return unit.canReceive();
    }

    @Override
    public boolean canExtract() {
        return unit.canExtract();
    }
}
