package org.academy.internal.common.structure.transaction;

import org.academy.api.common.data.TagValues;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.structure.StructureCaptureRequest;
import org.academy.api.common.structure.upgrade.StructureProvenance;
import org.academy.internal.common.structure.DurableFile;
import org.academy.internal.common.structure.upgrade.lifecycle.StructureProvenanceCodec;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.zip.GZIPOutputStream;

public final class StructureTransactionJournal {
    public static final String DIRECTORY_NAME = "structure_transactions";
    public static final int MAX_PAYLOAD_BYTES = 1024 * 1024;
    public static final int MAX_CELLS = StructureCaptureRequest.MAXIMUM_BLOCKS;
    private static final int VERSION = 2;
    private static final String SUFFIX = ".dat";

    public enum Stage {
        PREPARED(1),
        TARGET_ALLOCATED(2),
        COPIED(3),
        COMMIT_DECIDED(4),
        PUBLISHED(5);

        private final int value;

        Stage(int value) {
            this.value = value;
        }

        public int value() {
            return value;
        }

        public static Stage fromValue(int value) {
            for (var stage : values()) {
                if (stage.value == value) return stage;
            }
            throw new IllegalArgumentException("Unknown structure transaction stage: " + value);
        }
    }

    public record Cell(BlockPos position, CompoundTag payload) {
        public Cell {
            position = Objects.requireNonNull(position, "position").immutable();
            payload = Objects.requireNonNull(payload, "payload").copy();
        }

        @Override
        public CompoundTag payload() {
            return payload.copy();
        }
    }

    public record Record(
            UUID transactionId,
            ResourceLocation backend,
            ResourceLocation hostDimension,
            BlockPos origin,
            Stage stage,
            @Nullable UUID targetStructure,
            List<Cell> cells,
            @Nullable CompoundTag failureEvidence,
            StructureProvenance.@Nullable Metadata provenance
    ) {

        public Record(UUID transactionId, ResourceLocation backend, ResourceLocation hostDimension, BlockPos origin,
                      Stage stage, @Nullable UUID targetStructure, List<Cell> cells,
                      @Nullable CompoundTag failureEvidence) {
            this(transactionId, backend, hostDimension, origin, stage, targetStructure, cells, failureEvidence, null);
        }

        public Record {
            Objects.requireNonNull(transactionId, "transactionId");
            Objects.requireNonNull(backend, "backend");
            Objects.requireNonNull(hostDimension, "hostDimension");
            origin = Objects.requireNonNull(origin, "origin").immutable();
            Objects.requireNonNull(stage, "stage");
            Objects.requireNonNull(cells, "cells");
            if (cells.isEmpty() || cells.size() > MAX_CELLS) {
                throw new IllegalArgumentException("A structure transaction journal requires 1 to "
                        + MAX_CELLS + " cells");
            }
            if (stage == Stage.PREPARED && targetStructure != null) {
                throw new IllegalArgumentException("A prepared transaction has no target identity yet");
            }
            if (stage != Stage.PREPARED && targetStructure == null) {
                throw new IllegalArgumentException("An allocated transaction requires its target identity");
            }
            var positions = new LinkedHashSet<BlockPos>();
            for (var cell : cells) {
                Objects.requireNonNull(cell, "cell");
                if (!positions.add(cell.position())) {
                    throw new IllegalArgumentException("Duplicate journal cell " + cell.position());
                }
            }
            cells = List.copyOf(cells);
            failureEvidence = failureEvidence == null ? null : failureEvidence.copy();
            if (provenance != null && (provenance.source() != StructureProvenance.CreationKind.SKILL_CAPTURE
                    || !provenance.creationOperationId().equals(transactionId))) {
                throw new IllegalArgumentException("Capture provenance must belong to this transaction");
            }
        }

        public Record withStage(Stage replacement) {
            Objects.requireNonNull(replacement, "replacement");
            if (replacement.compareTo(stage) < 0) {
                throw new IllegalArgumentException("Journal stages cannot move backwards");
            }
            return new Record(transactionId, backend, hostDimension, origin, replacement,
                    targetStructure, cells, failureEvidence, provenance);
        }

        public Record withTarget(UUID replacement) {
            Objects.requireNonNull(replacement, "replacement");
            var nextStage = stage == Stage.PREPARED ? Stage.TARGET_ALLOCATED : stage;
            return new Record(transactionId, backend, hostDimension, origin, nextStage,
                    replacement, cells, failureEvidence, provenance);
        }

        public Record withEvidence(CompoundTag evidence) {
            return new Record(transactionId, backend, hostDimension, origin, stage,
                    targetStructure, cells, Objects.requireNonNull(evidence, "evidence"), provenance);
        }
    }

    private final Path directory;
    private final DurableFile.FileOperations fileOperations;
    private final Map<UUID, Record> records = new LinkedHashMap<>();
    private List<String> corrupt = List.of();
    private boolean healthy;
    private @Nullable CompletableFuture<Snapshot> refresh;
    private boolean refreshInvalidated;

    public StructureTransactionJournal(Path directory) throws IOException {
        this(directory, DurableFile.FileOperations.DEFAULT);
    }

    public static StructureTransactionJournal atomicOnly(Path directory) throws IOException {
        return atomicOnly(directory, DurableFile.FileOperations.DEFAULT);
    }

    static StructureTransactionJournal atomicOnly(Path directory, DurableFile.FileOperations operations) throws IOException {
        return new StructureTransactionJournal(directory, (source, target, atomic) -> {
            if (!atomic) throw new IOException("Atomic transaction replacement is required");
            operations.move(source, target, true);
        });
    }

    StructureTransactionJournal(Path directory, DurableFile.FileOperations fileOperations) throws IOException {
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
        this.fileOperations = Objects.requireNonNull(fileOperations, "fileOperations");
        Files.createDirectories(this.directory);
        readSnapshot();
    }

    private static Snapshot scan(Path directory) {
        var records = new LinkedHashMap<UUID, Record>();
        var corrupt = new ArrayList<String>();
        try (var files = Files.list(directory)) {
            var candidates = files.filter(path -> path.getFileName().toString().endsWith(SUFFIX))
                    .sorted(Comparator.comparing(Path::toString)).toList();
            for (var file : candidates) {
                if (!Files.isRegularFile(file)) continue;
                try {
                    var decoded = decodeFile(file);
                    var previous = records.putIfAbsent(decoded.transactionId(), decoded);
                    if (previous != null) {

                        records.remove(decoded.transactionId());
                        corrupt.add(file.getFileName().toString());
                    }
                } catch (IOException | RuntimeException malformed) {

                    corrupt.add(file.getFileName().toString());
                }
            }
            return new Snapshot(true, List.copyOf(records.values()), corrupt);
        } catch (IOException | RuntimeException unavailable) {
            return Snapshot.UNAVAILABLE;
        }
    }

    private void applySnapshot(Snapshot snapshot) {
        healthy = snapshot.readable();
        corrupt = snapshot.corruptFiles();
        records.clear();
        for (var record : snapshot.records()) records.put(record.transactionId(), record);
    }

    public boolean healthy() {
        return healthy;
    }

    public List<Record> records() {
        return healthy ? readSnapshot().records() : List.copyOf(records.values());
    }

    public Snapshot readSnapshot() {
        refreshInvalidated = true;
        var snapshot = scan(directory);
        applySnapshot(snapshot);
        return snapshot;
    }

    public Snapshot pollSnapshot(Executor executor) {
        if (refresh != null) {
            if (!refresh.isDone()) {
                return refreshInvalidated ? currentSnapshot() : Snapshot.UNAVAILABLE;
            }
            if (!refreshInvalidated) {
                applySnapshot(refresh.isCompletedExceptionally() ? Snapshot.UNAVAILABLE : refresh.resultNow());
            }
            refresh = null;
        }
        var path = directory;
        try {
            refreshInvalidated = false;
            refresh = CompletableFuture.supplyAsync(() -> scan(path), executor);
        } catch (RejectedExecutionException rejected) {
            return Snapshot.UNAVAILABLE;
        }
        return currentSnapshot();
    }

    private Snapshot currentSnapshot() {
        return new Snapshot(healthy, List.copyOf(records.values()), corrupt);
    }

    public record Snapshot(boolean readable, List<Record> records, List<String> corruptFiles) {
        private static final Snapshot UNAVAILABLE = new Snapshot(false, List.of(), List.of());

        public Snapshot { records = List.copyOf(records); corruptFiles = List.copyOf(corruptFiles); }
    }

    public Optional<Record> find(UUID transactionId) {
        return Optional.ofNullable(records.get(Objects.requireNonNull(transactionId, "transactionId")));
    }

    public boolean exists(UUID transactionId) {
        return records.containsKey(Objects.requireNonNull(transactionId, "transactionId"));
    }

    public List<String> corruptFiles() {
        return List.copyOf(corrupt);
    }

    public void persist(Record record) throws IOException {
        Objects.requireNonNull(record, "record");
        if (!healthy) throw new IOException("Structure transaction journal is unavailable");
        var existing = records.get(record.transactionId());
        if (existing != null && record.stage().compareTo(existing.stage()) < 0) {
            throw new IOException("Refusing to move a persisted transaction stage backwards");
        }
        if (existing != null && !Objects.equals(existing.provenance(), record.provenance())) {
            throw new IOException("Refusing to replace capture creation metadata after preparation");
        }
        refreshInvalidated = true;
        writeAtomically(file(record.transactionId()), encode(record));
        records.put(record.transactionId(), record);
    }

    public void delete(UUID transactionId) throws IOException {
        Objects.requireNonNull(transactionId, "transactionId");
        if (!healthy) throw new IOException("Structure transaction journal is unavailable");
        refreshInvalidated = true;
        Files.deleteIfExists(file(transactionId));
        records.remove(transactionId);
    }

    private Path file(UUID transactionId) {
        return directory.resolve(transactionId + SUFFIX);
    }

    private static Record decodeFile(Path file) throws IOException {
        var attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || attributes.size() > MAX_PAYLOAD_BYTES) {
            throw new IOException("Structure transaction record is not a bounded regular file");
        }
        var root = NbtIo.readCompressed(file, NbtAccounter.create(MAX_PAYLOAD_BYTES));
        var record = decode(root);
        var expected = record.transactionId() + SUFFIX;
        if (!file.getFileName().toString().equals(expected)) {
            throw new IOException("Structure transaction record name does not match its identity");
        }
        return record;
    }

    private static CompoundTag encode(Record record) {
        var root = new CompoundTag();
        root.putInt("version", VERSION);
        root.putString("transaction_id", record.transactionId().toString());
        root.putString("backend", record.backend().toString());
        root.putString("host_dimension", record.hostDimension().toString());
        root.putInt("stage", record.stage().value());
        var origin = new CompoundTag();
        origin.putInt("x", record.origin().getX());
        origin.putInt("y", record.origin().getY());
        origin.putInt("z", record.origin().getZ());
        root.put("origin", origin);
        if (record.targetStructure() != null) {
            root.putString("target_structure", record.targetStructure().toString());
        }
        var cells = new ListTag();
        for (var cell : record.cells()) {
            var child = new CompoundTag();
            child.putInt("x", cell.position().getX());
            child.putInt("y", cell.position().getY());
            child.putInt("z", cell.position().getZ());
            child.put("payload", cell.payload());
            cells.add(child);
        }
        root.put("cells", cells);
        if (record.failureEvidence() != null) {
            root.put("failure_evidence", record.failureEvidence());
        }
        if (record.provenance() != null) root.put("provenance", StructureProvenanceCodec.encode(record.provenance()));
        return root;
    }

    private static Record decode(CompoundTag root) throws IOException {
        requireType(root, "version", Tag.TAG_INT);
        int version = TagValues.getInt(root, "version").orElseThrow();
        if (version != 1 && version != VERSION) {
            throw new IOException("Unknown structure transaction journal version");
        }
        for (var key : List.of("transaction_id", "backend", "host_dimension")) {
            requireType(root, key, Tag.TAG_STRING);
        }
        requireType(root, "stage", Tag.TAG_INT);
        requireType(root, "origin", Tag.TAG_COMPOUND);
        requireType(root, "cells", Tag.TAG_LIST);
        var originTag = TagValues.getCompound(root, "origin").orElseThrow();
        for (var key : List.of("x", "y", "z")) requireType(originTag, key, Tag.TAG_INT);
        var cellsTag = TagValues.getList(root, "cells").orElseThrow();
        if (cellsTag.isEmpty() || cellsTag.size() > MAX_CELLS) {
            throw new IOException("Invalid structure transaction cell count");
        }
        var cells = new ArrayList<Cell>(cellsTag.size());
        for (var value : cellsTag) {
            if (!(value instanceof CompoundTag child)) {
                throw new IOException("Expected a structure transaction cell");
            }
            for (var key : List.of("x", "y", "z")) requireType(child, key, Tag.TAG_INT);
            requireType(child, "payload", Tag.TAG_COMPOUND);
            cells.add(new Cell(new BlockPos(TagValues.getInt(child, "x").orElseThrow(),
                    TagValues.getInt(child, "y").orElseThrow(), TagValues.getInt(child, "z").orElseThrow()),
                    TagValues.getCompound(child, "payload").orElseThrow()));
        }
        UUID target = null;
        if (root.get("target_structure") != null) {
            requireType(root, "target_structure", Tag.TAG_STRING);
            target = UUID.fromString(TagValues.getString(root, "target_structure").orElseThrow());
        }
        CompoundTag evidence = null;
        if (root.get("failure_evidence") != null) {
            requireType(root, "failure_evidence", Tag.TAG_COMPOUND);
            evidence = TagValues.getCompound(root, "failure_evidence").orElseThrow();
        }
        try {
            StructureProvenance.Metadata provenance = null;
            if (root.contains("provenance")) {
                requireType(root, "provenance", Tag.TAG_COMPOUND);
                provenance = StructureProvenanceCodec.decode(TagValues.getCompound(root, "provenance").orElseThrow());
            }
            return new Record(UUID.fromString(TagValues.getString(root, "transaction_id").orElseThrow()),
                    ResourceLocation.parse(TagValues.getString(root, "backend").orElseThrow()),
                    ResourceLocation.parse(TagValues.getString(root, "host_dimension").orElseThrow()),
                    new BlockPos(TagValues.getInt(originTag, "x").orElseThrow(), TagValues.getInt(originTag, "y").orElseThrow(),
                            TagValues.getInt(originTag, "z").orElseThrow()),
                    Stage.fromValue(TagValues.getInt(root, "stage").orElseThrow()), target, cells, evidence, provenance);
        } catch (IllegalArgumentException | IllegalStateException invalid) {
            throw new IOException("Invalid structure transaction identity", invalid);
        }
    }

    private static void requireType(CompoundTag tag, String key, byte type) throws IOException {
        var value = tag.get(key);
        if (value == null || value.getId() != type) {
            throw new IOException("Missing or invalid structure transaction field: " + key);
        }
    }

    private void writeAtomically(Path target, CompoundTag payload) throws IOException {
        var size = payload.sizeInBytes();
        if (size < 0 || size > MAX_PAYLOAD_BYTES) {
            throw new IOException("Structure transaction payload is too large");
        }
        var encoded = new ByteArrayOutputStream();
        try (var output = new DataOutputStream(new GZIPOutputStream(encoded))) {

            NbtIo.writeUnnamedTag(payload, output);
        }
        var data = encoded.toByteArray();
        if (data.length > MAX_PAYLOAD_BYTES) {
            throw new IOException("Structure transaction payload is too large");
        }
        try {
            var decoded = NbtIo.readCompressed(new ByteArrayInputStream(data), NbtAccounter.create(MAX_PAYLOAD_BYTES));
            if (!payload.equals(decoded)) {
                throw new IOException("Structure transaction payload did not round-trip without changes");
            }
        } catch (RuntimeException invalid) {
            throw new IOException("Structure transaction payload exceeds decoding limits", invalid);
        }
        DurableFile.writeAtomically(target, data, fileOperations);
    }
}
