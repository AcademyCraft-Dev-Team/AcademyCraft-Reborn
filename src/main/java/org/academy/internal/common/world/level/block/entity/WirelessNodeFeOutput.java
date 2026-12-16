package org.academy.internal.common.world.level.block.entity;

import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.transaction.SnapshotJournal;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

/** Shared push/pull FE budget for all six faces of a wireless node. */
final class WirelessNodeFeOutput implements EnergyHandler {
    private final WirelessNodeBlockEntity node;
    private int outputTick = Integer.MIN_VALUE;
    private int outputUsed;
    private final SnapshotJournal<Snapshot> journal = new SnapshotJournal<>() {
        @Override
        protected Snapshot createSnapshot() {
            return new Snapshot(node.getEnergyStored(), outputUsed);
        }

        @Override
        protected void revertToSnapshot(Snapshot snapshot) {
            node.setEnergyDuringTransaction(snapshot.energy());
            outputUsed = snapshot.used();
        }

        @Override
        protected void onRootCommit(Snapshot originalState) {
            node.markEnergyChanged();
        }
    };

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
    public long getAmountAsLong() {
        return node.getEnergyStored();
    }

    int extractForItem(int amount, boolean simulate) {
        int extracted = Math.clamp(amount, 0, available());
        if (!simulate && extracted > 0) {
            outputUsed += extracted;
            node.setEnergyStored(node.getEnergyStored() - extracted);
        }
        return extracted;
    }

    @Override
    public long getCapacityAsLong() {
        return node.getMaxEnergyStorage();
    }

    @Override
    public int insert(int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonNegative(amount);
        return 0;
    }

    @Override
    public int extract(int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonNegative(amount);
        int extracted = Math.min(amount, available());
        if (extracted > 0) {
            journal.updateSnapshots(transaction);
            node.setEnergyDuringTransaction(node.getEnergyStored() - extracted);
            outputUsed += extracted;
        }
        return extracted;
    }

    private record Snapshot(int energy, int used) {
    }
}
