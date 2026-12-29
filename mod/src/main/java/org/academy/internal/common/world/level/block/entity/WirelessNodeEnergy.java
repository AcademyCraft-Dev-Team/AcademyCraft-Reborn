package org.academy.internal.common.world.level.block.entity;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.energy.IEnergyStorage;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity.FaceMode;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;

final class WirelessNodeEnergy {
    private final WirelessNodeBlockEntity node;
    private final EnumMap<Direction, Port> ports = new EnumMap<>(Direction.class);
    private final Port unsided = new Port(null);
    private int budgetTick = Integer.MIN_VALUE;
    private int inputUsed;
    private int outputUsed;

    WirelessNodeEnergy(WirelessNodeBlockEntity node) {
        this.node = node;
    }

    @Nullable IEnergyStorage port(@Nullable Direction side) {
        var port = side == null ? unsided : ports.computeIfAbsent(side, Port::new);
        return port.mode() == FaceMode.DISABLED ? null : port;
    }

    private boolean ready() {
        if (!(node.getLevel() instanceof ServerLevel level) || node.isRemoved()) return false;
        int tick = level.getServer().getTickCount();
        if (budgetTick != tick) {
            budgetTick = tick;
            inputUsed = 0;
            outputUsed = 0;
        }
        return true;
    }

    int available() {
        return ready() ? Math.min(node.getEnergyStored(), node.getEnergyTransferRate() - outputUsed) : 0;
    }

    private int space() {
        return ready() ? Math.min(node.getMaxEnergyStorage() - node.getEnergyStored(),
                node.getEnergyTransferRate() - inputUsed) : 0;
    }

    int extractForItem(int amount, boolean simulate) {
        int extracted = Math.clamp(amount, 0, available());
        if (!simulate && extracted > 0) {
            outputUsed += extracted;
            node.setEnergyStored(node.getEnergyStored() - extracted);
            node.recordTransfer(0, extracted);
        }
        return extracted;
    }

    private final class Port implements IEnergyStorage {
        private final @Nullable Direction side;

        private Port(@Nullable Direction side) {
            this.side = side;
        }

        private FaceMode mode() {
            return node.faceMode(side);
        }

        @Override
        public int getEnergyStored() {
            return node.getEnergyStored();
        }

        @Override
        public int getMaxEnergyStored() {
            return node.getMaxEnergyStorage();
        }

        @Override
        public boolean canExtract() {
            return mode() == FaceMode.OUTPUT;
        }

        @Override
        public boolean canReceive() {
            return mode() == FaceMode.INPUT;
        }

        @Override
        public int extractEnergy(int amount, boolean simulate) {
            return canExtract() ? extractForItem(amount, simulate) : 0;
        }

        @Override
        public int receiveEnergy(int amount, boolean simulate) {
            if (!canReceive()) return 0;
            int inserted = Math.clamp(amount, 0, space());
            if (!simulate && inserted > 0) {
                inputUsed += inserted;
                node.setEnergyStored(node.getEnergyStored() + inserted);
                node.recordTransfer(inserted, 0);
            }
            return inserted;
        }
    }
}
