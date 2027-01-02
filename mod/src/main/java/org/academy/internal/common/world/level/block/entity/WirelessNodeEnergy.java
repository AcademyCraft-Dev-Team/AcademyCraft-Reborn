package org.academy.internal.common.world.level.block.entity;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.transaction.SnapshotJournal;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity.FaceMode;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;

final class WirelessNodeEnergy {
    private final WirelessNodeBlockEntity node;
    private final EnumMap<Direction, Port> ports = new EnumMap<>(Direction.class);
    private final Port unsided = new Port(null);
    private final SnapshotJournal<Snapshot> journal = new SnapshotJournal<>() {
        @Override
        protected Snapshot createSnapshot() {
            return new Snapshot(node.getEnergyStored(), inputUsed, outputUsed);
        }

        @Override
        protected void revertToSnapshot(Snapshot snapshot) {
            node.setEnergyDuringTransaction(snapshot.energy());
            inputUsed = snapshot.input();
            outputUsed = snapshot.output();
        }

        @Override
        protected void onRootCommit(Snapshot original) {
            node.recordTransfer(inputUsed - original.input(), outputUsed - original.output());
            node.markEnergyChanged();
        }
    };
    private int budgetTick = Integer.MIN_VALUE;
    private int inputUsed;
    private int outputUsed;

    WirelessNodeEnergy(WirelessNodeBlockEntity node) {
        this.node = node;
    }

    @Nullable EnergyHandler port(@Nullable Direction side) {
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

    int extract(int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonNegative(amount);
        int extracted = Math.min(amount, available());
        if (extracted > 0) {
            journal.updateSnapshots(transaction);
            node.setEnergyDuringTransaction(node.getEnergyStored() - extracted);
            outputUsed += extracted;
        }
        return extracted;
    }

    private record Snapshot(int energy, int input, int output) {
    }

    private final class Port implements EnergyHandler {
        private final @Nullable Direction side;

        private Port(@Nullable Direction side) {
            this.side = side;
        }

        private FaceMode mode() {
            return node.faceMode(side);
        }

        @Override
        public long getAmountAsLong() {
            return node.getEnergyStored();
        }

        @Override
        public long getCapacityAsLong() {
            return node.getMaxEnergyStorage();
        }

        @Override
        public int extract(int amount, TransactionContext transaction) {
            return mode() == FaceMode.OUTPUT ? WirelessNodeEnergy.this.extract(amount, transaction) : 0;
        }

        @Override
        public int insert(int amount, TransactionContext transaction) {
            TransferPreconditions.checkNonNegative(amount);
            if (mode() != FaceMode.INPUT) return 0;
            int inserted = Math.min(amount, space());
            if (inserted > 0) {
                journal.updateSnapshots(transaction);
                node.setEnergyDuringTransaction(node.getEnergyStored() + inserted);
                inputUsed += inserted;
            }
            return inserted;
        }
    }
}
