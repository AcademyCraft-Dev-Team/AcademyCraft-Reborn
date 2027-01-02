package org.academy.internal.common.ability.spatial;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.*;

class TransferJournalTest {
    @TempDir Path directory;

    @Test
    void recoveryPollDoesNotWaitForOrDuplicatePendingScan() throws IOException {
        var journal = TransferJournal.atomicOnly(directory);
        var jobs = new ArrayDeque<Runnable>();
        var evidence = Files.writeString(directory.resolve("bad.dat"), "damaged");
        assertTrue(journal.pollSnapshot(jobs::add).corruptFiles().isEmpty());
        for (int i = 0; i < 25; i++) {
            assertFalse(journal.pollSnapshot(jobs::add).readable());
        }
        assertEquals(1, jobs.size());
        jobs.remove().run();
        var loaded = journal.pollSnapshot(jobs::add);
        assertEquals(List.of("bad.dat"), loaded.corruptFiles());
        assertTrue(Files.exists(evidence));
        assertEquals(1, jobs.size());
    }

    @Test
    void staleScanCannotLoseNewTransfersOrReplayPublishedOnes() throws IOException {
        var jobs = new ArrayDeque<Runnable>();
        var journal = TransferJournal.atomicOnly(directory);
        var record = new TransferJournal.Record(UUID.randomUUID(),
                ResourceLocation.parse("academy:zero_dimension_blocks"),
                ResourceLocation.parse("minecraft:overworld"), BlockPos.ZERO,
                TransferJournal.Stage.PREPARED, null,
                List.of(new TransferJournal.Cell(BlockPos.ZERO, new CompoundTag())), null);
        journal.pollSnapshot(jobs::add);
        jobs.remove().run();
        journal.persist(record);
        assertEquals(List.of(record), journal.pollSnapshot(jobs::add).records());
        jobs.remove().run();
        journal.persist(record.withTarget(record.transactionId()).withStage(TransferJournal.Stage.PUBLISHED));
        journal.delete(record.transactionId());
        assertTrue(journal.pollSnapshot(jobs::add).records().isEmpty());
        assertTrue(journal.find(record.transactionId()).isEmpty());
    }

    @Test
    void failedRefreshCanRecoverWithoutReopeningTheJournal() throws IOException {
        var folder = directory.resolve("transfers");
        var journal = TransferJournal.atomicOnly(folder);
        assertFalse(journal.pollSnapshot(job -> { throw new RejectedExecutionException(); }).readable());
        Files.delete(folder);
        journal.pollSnapshot(Runnable::run);
        Files.createDirectory(folder);
        assertFalse(journal.pollSnapshot(Runnable::run).readable());
        assertTrue(journal.pollSnapshot(Runnable::run).readable());
    }
}
