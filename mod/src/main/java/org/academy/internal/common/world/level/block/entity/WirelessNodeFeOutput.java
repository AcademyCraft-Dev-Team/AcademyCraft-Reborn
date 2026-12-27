package org.academy.internal.common.world.level.block.entity;

import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.energy.IEnergyStorage;

final class WirelessNodeFeOutput implements IEnergyStorage {
    private final WirelessNodeBlockEntity node;
    private int outputTick = Integer.MIN_VALUE;
    private int outputUsed;
    WirelessNodeFeOutput(WirelessNodeBlockEntity node) {
        this.node = node;
    }

    int available() {
        if (!(node.getLevel() instanceof ServerLevel level) || node.isRemoved()) return 0;
        int tick = level.getServer().getTickCount();
        if (outputTick != tick) {
            outputTick = tick;
            outputUsed = 0;
        }
        return Math.min(node.getEnergyStored(), node.getEnergyTransferRate() - outputUsed);
    }

    @Override
    public int getEnergyStored() {
        return node.getEnergyStored();
    }

    @Override
    public int extractEnergy(int amount, boolean simulate) {
        int extracted = Math.clamp(amount, 0, available());
        if (!simulate && extracted > 0) {
            outputUsed += extracted;
            node.setEnergyStored(node.getEnergyStored() - extracted);
        }
        return extracted;
    }

    @Override
    public int getMaxEnergyStored() {
        return node.getMaxEnergyStorage();
    }

    @Override
    public int receiveEnergy(int amount, boolean simulate) {
        return 0;
    }

    @Override
    public boolean canReceive() {
        return false;
    }

    @Override
    public boolean canExtract() {
        return true;
    }
}
