package org.academy.internal.common.ability.spatial;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.StructureBlockData;
import org.academy.api.server.ability.spatial.BlockSpatialTransfers;
import org.academy.internal.common.ability.teleport.chunk.ChunkTicketLeaseManager;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion;
import org.academy.internal.common.structure.BlockStructureTransferState;
import org.academy.internal.common.structure.transaction.PayloadIsolation;
import org.academy.internal.common.structure.transaction.StructureCellPayload;
import org.academy.internal.common.structure.transaction.StructureTransactionJournal;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.academy.api.server.ability.spatial.BlockSpatialTransfers.Status;
import static org.academy.internal.common.structure.transaction.StructureTransactionJournal.Stage;

/** A shared durable decision covers both worlds. Payload isolation remains held after uncertain failures. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class BlockTransferTransactions {
    private static final Identifier BACKEND = AcademyCraft.academy("zero_dimension_blocks");
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final Map<MinecraftServer, Context> CONTEXTS = new HashMap<>();

    private BlockTransferTransactions() {}

    static BlockSpatialTransfers.Result commit(BlockTransferRuntime.Plan plan) {
        Context context;
        try { context = context(plan.server()); }
        catch (IOException unavailable) { return BlockTransferRuntime.failure(Status.UNAVAILABLE, "journal_unavailable"); }
        if (!context.journal.healthy()) return BlockTransferRuntime.failure(Status.UNAVAILABLE, "journal_unavailable");
        var id = plan.preview().id();
        var sourceWrites = new BlockStructureTransferState(false);
        var targetWrites = new BlockStructureTransferState(false);
        var record = encode(plan);
        boolean journaled = false;
        boolean decided = false;
        lock(plan.source(), plan.destination(), plan.cells(), id);
        try {
            context.journal.persist(record);
            journaled = true;
            record = record.withTarget(id);
            context.journal.persist(record);
            for (var cell : plan.cells()) {
                if (!StructureCellPayload.read(plan.source(), cell.from()).equals(cell.source())) {
                    throw new IllegalStateException("Source payload changed before removal");
                }
                sourceWrites.writeCell(plan.source(), cell.from(), Blocks.AIR.defaultBlockState(), null, FLAGS);
            }
            for (var cell : plan.cells()) {
                if (!StructureCellPayload.read(plan.destination(), cell.to()).equals(cell.before())) {
                    throw new IllegalStateException("Destination payload changed before placement");
                }
                targetWrites.writeCell(plan.destination(), cell.to(), cell.after().state(), cell.after().blockEntityData(), FLAGS);
            }
            if (!sourceWrites.matchesAfterImages(plan.source()) || !targetWrites.matchesAfterImages(plan.destination())) {
                throw new IllegalStateException("Spatial block payload changed during transfer");
            }
            for (var cell : plan.cells()) {
                if (!cell.after().state().canSurvive(plan.destination(), cell.to())) throw new IllegalStateException("Destination support missing");
            }
            record = record.withStage(Stage.COPIED);
            context.journal.persist(record);
            flush(plan.source(), plan.destination());
            record = record.withStage(Stage.COMMIT_DECIDED);
            context.journal.persist(record);
            decided = true;
            context.journal.persist(record.withStage(Stage.PUBLISHED));
            context.journal.delete(id);
            PayloadIsolation.release(plan.server(), id);
            notifyNeighbors(plan.source(), plan.destination(), plan.cells());
            return new BlockSpatialTransfers.Result(Status.TRANSFERRED, plan.preview(), "transferred");
        } catch (RuntimeException | IOException failure) {
            if (!journaled) {
                PayloadIsolation.release(plan.server(), id);
                return BlockTransferRuntime.failure(Status.UNAVAILABLE, "journal_unavailable");
            }
            if (!decided && sourceWrites.canRollback(plan.source()) && targetWrites.canRollback(plan.destination())) {
                try {
                    if (targetWrites.rollback(plan.destination(), FLAGS) && sourceWrites.rollback(plan.source(), FLAGS)) {
                        flush(plan.source(), plan.destination());
                        context.journal.delete(id);
                        PayloadIsolation.release(plan.server(), id);
                        return BlockTransferRuntime.failure(Status.UNAVAILABLE, "transfer_rolled_back");
                    }
                } catch (RuntimeException | IOException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
            }
            if (!decided) {
                context.quarantined.add(id);
                var evidence = new CompoundTag();
                evidence.putBoolean("requires_review", true);
                try { context.journal.persist(record.withEvidence(evidence)); }
                catch (IOException journalFailure) { failure.addSuppressed(journalFailure); }
            }
            AcademyCraft.LOGGER.error("Spatial block transfer {} retains both endpoint locks for recovery", id, failure);
            return BlockTransferRuntime.failure(Status.RECOVERY_REQUIRED, "ownership_recovery_required");
        }
    }

    private static StructureTransactionJournal.Record encode(BlockTransferRuntime.Plan plan) {
        var cells = new ArrayList<StructureTransactionJournal.Cell>();
        for (var cell : plan.cells()) {
            var payload = new CompoundTag();
            payload.putString("destination_dimension", plan.destination().dimension().identifier().toString());
            payload.putInt("destination_x", cell.to().getX());
            payload.putInt("destination_y", cell.to().getY());
            payload.putInt("destination_z", cell.to().getZ());
            payload.put("source", StructureCellPayload.encode(plan.source(), cell.source()));
            payload.put("before", StructureCellPayload.encode(plan.destination(), cell.before()));
            payload.put("after", StructureCellPayload.encode(plan.destination(), cell.after()));
            cells.add(new StructureTransactionJournal.Cell(cell.from(), payload));
        }
        return new StructureTransactionJournal.Record(plan.preview().id(), BACKEND,
                plan.source().dimension().identifier(), BlockTransferRuntime.minimum(plan.preview().sources()),
                Stage.PREPARED, null, cells, null);
    }

    private static Context context(MinecraftServer server) throws IOException {
        var existing = CONTEXTS.get(server);
        if (existing != null) return existing;
        var directory = server.getWorldPath(LevelResource.ROOT).resolve("data/academy/zero_dimension_transfers");
        var result = new Context(StructureTransactionJournal.atomicOnly(directory));
        CONTEXTS.put(server, result);
        for (var record : result.journal.records()) {
            try {
                var recovery = decode(server, record);
                lock(recovery.source, recovery.destination, recovery.cells, record.transactionId());
                if (record.failureEvidence() != null && record.failureEvidence().getBooleanOr("requires_review", false)) {
                    result.quarantined.add(record.transactionId());
                }
            } catch (RuntimeException invalid) {
                result.quarantined.add(record.transactionId());
                AcademyCraft.LOGGER.error("Cannot decode spatial block recovery {}", record.transactionId(), invalid);
            }
        }
        return result;
    }

    private static Recovery decode(MinecraftServer server, StructureTransactionJournal.Record record) {
        if (!record.backend().equals(BACKEND) || record.cells().size() > BlockSpatialTransfers.MAX_CELLS) {
            throw new IllegalArgumentException("Unknown spatial block journal");
        }
        var source = server.getLevel(ResourceKey.create(Registries.DIMENSION, record.hostDimension()));
        if (source == null) throw new IllegalStateException("Source world missing");
        ServerLevel destination = null;
        var cells = new ArrayList<BlockTransferRuntime.Cell>();
        var targets = new HashSet<BlockPos>();
        for (var image : record.cells()) {
            var tag = image.payload();
            var level = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                    Identifier.parse(tag.getString("destination_dimension").orElseThrow())));
            if (level == null || destination != null && destination != level) throw new IllegalStateException("Destination world missing");
            destination = level;
            var position = new BlockPos(tag.getInt("destination_x").orElseThrow(), tag.getInt("destination_y").orElseThrow(),
                    tag.getInt("destination_z").orElseThrow());
            if (!targets.add(position)) throw new IllegalStateException("Duplicate destination cell");
            cells.add(new BlockTransferRuntime.Cell(image.position(), position,
                    StructureCellPayload.decode(source, tag.getCompound("source").orElseThrow()),
                    StructureCellPayload.decode(level, tag.getCompound("before").orElseThrow()),
                    StructureCellPayload.decode(level, tag.getCompound("after").orElseThrow())));
        }
        if (destination == null) throw new IllegalStateException("Spatial block journal has no destination cells");
        return new Recovery(source, destination, cells);
    }

    private static void recover(MinecraftServer server, Context context, StructureTransactionJournal.Record record) throws IOException {
        var recovery = decode(server, record);
        var lease = "zero_block_recovery_" + record.transactionId();
        try {
            load(recovery.source, recovery.cells.stream().map(BlockTransferRuntime.Cell::from).toList(), lease + "_source");
            load(recovery.destination, recovery.cells.stream().map(BlockTransferRuntime.Cell::to).toList(), lease + "_destination");
            boolean committed = record.stage().compareTo(Stage.COMMIT_DECIDED) >= 0;
            var air = new StructureBlockData(Blocks.AIR.defaultBlockState());
            for (var cell : recovery.cells) {
                var source = StructureCellPayload.read(recovery.source, cell.from());
                var destination = StructureCellPayload.read(recovery.destination, cell.to());
                if (!(source.equals(cell.source()) || source.equals(air))
                        || !(destination.equals(cell.before()) || destination.equals(cell.after()))) {
                    throw new IllegalStateException("Recovery cell has an unknown owner");
                }
            }
            // Erase the losing endpoint before restoring the sole winning inventory image.
            for (var cell : recovery.cells) {
                if (committed) StructureCellPayload.write(recovery.source, cell.from(), air, FLAGS);
                else StructureCellPayload.write(recovery.destination, cell.to(), cell.before(), FLAGS);
            }
            for (var cell : recovery.cells) {
                if (committed) StructureCellPayload.write(recovery.destination, cell.to(), cell.after(), FLAGS);
                else StructureCellPayload.write(recovery.source, cell.from(), cell.source(), FLAGS);
            }
            flush(recovery.source, recovery.destination);
            context.journal.delete(record.transactionId());
            PayloadIsolation.release(server, record.transactionId());
            notifyNeighbors(recovery.source, recovery.destination, recovery.cells);
        } finally {
            ChunkTicketLeaseManager.release(lease + "_source");
            ChunkTicketLeaseManager.release(lease + "_destination");
        }
    }

    private static void load(ServerLevel level, List<BlockPos> cells, String owner) {
        var min = BlockTransferRuntime.minimum(cells);
        int maxX = cells.stream().mapToInt(BlockPos::getX).max().orElseThrow();
        int maxZ = cells.stream().mapToInt(BlockPos::getZ).max().orElseThrow();
        long count = (long) ((maxX >> 4) - (min.getX() >> 4) + 1) * ((maxZ >> 4) - (min.getZ() >> 4) + 1);
        if (count < 1 || count > 4) throw new IllegalArgumentException("Recovery chunk budget exceeded");
        ChunkTicketLeaseManager.acquireSpatial(level, owner, new ChunkLeapRegion(level.dimension(), min.getX() >> 4, min.getZ() >> 4,
                (maxX >> 4) - (min.getX() >> 4) + 1, (maxZ >> 4) - (min.getZ() >> 4) + 1));
        for (var position : cells) level.getChunkAt(position);
    }

    private static void lock(ServerLevel source, ServerLevel destination, List<BlockTransferRuntime.Cell> cells, UUID id) {
        PayloadIsolation.lock(source, cells.stream().map(BlockTransferRuntime.Cell::from).toList(), id);
        PayloadIsolation.lock(destination, cells.stream().map(BlockTransferRuntime.Cell::to).toList(), id);
    }

    private static void flush(ServerLevel source, ServerLevel destination) {
        source.save(null, true, false);
        if (source != destination) destination.save(null, true, false);
    }

    private static void notifyNeighbors(ServerLevel source, ServerLevel destination, List<BlockTransferRuntime.Cell> cells) {
        for (var cell : cells) {
            try {
                source.updateNeighborsAt(cell.from(), cell.source().state().getBlock());
                destination.updateNeighborsAt(cell.to(), cell.after().state().getBlock());
            } catch (RuntimeException failure) {
                AcademyCraft.LOGGER.error("Neighbor notification failed after committed spatial transfer at {} -> {}",
                        cell.from(), cell.to(), failure);
            }
        }
    }

    @SubscribeEvent public static void started(ServerStartedEvent event) {
        try { context(event.getServer()); }
        catch (IOException unavailable) { AcademyCraft.LOGGER.error("Cannot open spatial block journal", unavailable); }
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var context = CONTEXTS.get(event.getServer());
        if (context == null || event.getServer().getTickCount() % 20 != 0) return;
        for (var record : context.journal.records()) {
            if (context.quarantined.contains(record.transactionId())) continue;
            try { recover(event.getServer(), context, record); }
            catch (RuntimeException | IOException failure) {
                context.quarantined.add(record.transactionId());
                var evidence = new CompoundTag();
                evidence.putBoolean("requires_review", true);
                try { context.journal.persist(record.withEvidence(evidence)); }
                catch (IOException journalFailure) { failure.addSuppressed(journalFailure); }
                AcademyCraft.LOGGER.error("Spatial block journal {} requires recovery review", record.transactionId(), failure);
            }
            break;
        }
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        CONTEXTS.remove(event.getServer());
        PayloadIsolation.stop(event.getServer());
    }

    private record Recovery(ServerLevel source, ServerLevel destination, List<BlockTransferRuntime.Cell> cells) {}
    private static final class Context {
        final StructureTransactionJournal journal;
        final HashSet<UUID> quarantined = new HashSet<>();
        Context(StructureTransactionJournal journal) { this.journal = journal; }
    }
}
