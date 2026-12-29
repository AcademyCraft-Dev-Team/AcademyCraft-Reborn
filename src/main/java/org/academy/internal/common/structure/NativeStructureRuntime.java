package org.academy.internal.common.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.*;
import org.academy.internal.common.structure.space.NativeStructureDimensions;
import org.academy.internal.common.structure.space.NativeStructureManifest;
import org.academy.internal.common.structure.space.NativeStructureManifest.Entry;
import org.academy.internal.common.structure.space.NativeStructureTickets;
import org.academy.internal.common.structure.space.NativeStructureStorageErrors;
import org.academy.internal.common.structure.space.NativeStructureChanges;
import org.academy.internal.common.structure.space.NativeStructureViewCache;
import org.academy.internal.common.structure.space.NativeStructureChestSessions;
import org.academy.internal.common.structure.space.NativeStructureMiningSessions;
import org.academy.internal.common.structure.space.NativeStructurePoseHistory;
import org.academy.internal.common.structure.physics.NativeStructurePhysics;
import org.academy.internal.common.structure.physics.NativeStructurePhysicsAttachment;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** A bounded real-world container prototype. Each persistent identity exclusively owns one level. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class NativeStructureRuntime implements StructureBackend {
    public static final Identifier ID = AcademyCraft.academy("native_level");
    private static final int WRITE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE
            | Block.UPDATE_SKIP_ON_PLACE | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS
            | Block.UPDATE_SUPPRESS_DROPS;
    // Leave room for both images and their enclosing journal in the bounded recovery file.
    private static final int MAX_BLOCK_ENTITY_BYTES = 262_144;
    // Carrying mirrors the legacy platform tolerances: recovery is looser than standing.
    private static final double CARRY_SUPPORT_TOLERANCE = 0.18;
    private static final double CARRY_RECOVERY_TOLERANCE = 0.5;
    private static final double CARRY_ALIGNMENT_EPSILON = 1.0E-5;
    private static final Map<MinecraftServer, NativeStructureRuntime> SERVERS = new IdentityHashMap<>();
    private static final List<ChunkPos> CHUNKS = chunks();

    private final MinecraftServer server;
    private final boolean enabled;
    private final NativeStructurePhysics physics;
    private final NativeStructureManifest manifest;
    private final Map<UUID, Handle> loaded = new LinkedHashMap<>();
    private final Map<Integer, CompoundTag> pendingRecovery = new LinkedHashMap<>();
    // Keep ownership-bearing adapter objects alive when encoding or disk persistence fails.
    private final Map<Integer, Supplier<CompoundTag>> pendingAdapterRecovery = new LinkedHashMap<>();
    // Only checkpoints found failed at startup are retried automatically. A new native fault
    // must not enter an unbounded destroy/recreate loop during the same server session.
    private final Map<UUID, PhysicsStartupRecovery> pendingPhysicsRecovery = new LinkedHashMap<>();
    private boolean closed;
    private boolean stopping;
    private boolean dirty;
    private boolean physicsStepping;

    private NativeStructureRuntime(MinecraftServer server) {
        this.server = server;
        enabled = StructureBackendRouter.nativeEnabled(server);
        physics = new NativeStructurePhysics(server, this);
        try {
            manifest = new NativeStructureManifest(server.getWorldPath(LevelResource.ROOT)
                    .resolve("data/academy/native_structures"));
            if (!manifest.healthy()) {
                AcademyCraft.LOGGER.error("Native structure metadata is unreadable or invalid; backend disabled without replacing it");
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot open native structure manifest", failure);
        }
    }

    public static NativeStructureRuntime backend(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        if (!server.isSameThread()) throw new IllegalStateException("Structure access requires the server thread");
        synchronized (SERVERS) {
            return SERVERS.computeIfAbsent(server, NativeStructureRuntime::new);
        }
    }

    /** Read-only administrative view of currently loaded structures; does not load storage. */
    public List<StructureRef> loadedReferences() {
        requireThread();
        return loaded.values().stream().map(handle -> handle.reference).toList();
    }

    /** Read-only lookup: a targeting/control query must not create a backend or storage. */
    public static Optional<NativeStructureRuntime> existing(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        if (!server.isSameThread()) throw new IllegalStateException("Structure access requires the server thread");
        synchronized (SERVERS) {
            var runtime = SERVERS.get(server);
            return runtime == null || runtime.closed || runtime.stopping ? Optional.empty() : Optional.of(runtime);
        }
    }

    @Override
    public @NonNull Identifier id() {
        return ID;
    }

    /** Storage simulation stops immediately on unload/quarantine; chunk eviction may be deferred. */
    public static boolean canTickStorageLevel(ServerLevel level) {
        if (!NativeStructureDimensions.isStorageLevel(level.dimension())) return true;
        NativeStructureRuntime runtime;
        synchronized (SERVERS) { runtime = SERVERS.get(level.getServer()); }
        if (runtime == null || runtime.closed || runtime.stopping) return false;
        for (var handle : runtime.loaded.values()) {
            if (handle.level == level && !NativeStructureStorageErrors.failed(level)
                    && (handle.state == StructureLifecycle.LOADING
                    || handle.state == StructureLifecycle.ACTIVE)) return true;
        }
        return false;
    }

    @Override
    public @NonNull Optional<StructureHandle> createEmpty(@NonNull ServerLevel hostLevel, @NonNull StructurePose pose) {
        requireThread();
        if (!enabled) return Optional.empty();
        requireRunning();
        if (physicsStepping) throw new IllegalStateException("Cannot allocate during a physics step");
        Objects.requireNonNull(hostLevel, "hostLevel");
        Objects.requireNonNull(pose, "pose");
        if (hostLevel.getServer() != server || NativeStructureDimensions.isStorageLevel(hostLevel.dimension())
                || server.getLevel(hostLevel.dimension()) != hostLevel) {
            throw new IllegalArgumentException("A structure requires a live, non-storage host level");
        }
        if (!manifest.healthy()) return Optional.empty();
        for (int slot = 0; slot < NativeStructureDimensions.SLOT_COUNT; slot++) {
            final int candidate = slot;
            if (manifest.slotClaimed(slot) || manifest.hasRecovery(slot)
                    || manifest.entries().stream().anyMatch(entry -> entry.slot() == candidate)) continue;
            var level = server.getLevel(NativeStructureDimensions.slotKey(slot));
            if (level == null || NativeStructureStorageErrors.failed(level) || hasContents(level)
                    || NativeStructureStorageErrors.failed(level)) continue;
            var reference = new StructureRef(UUID.randomUUID(), hostLevel.dimension().identifier(), ID, 0);
            var entry = new Entry(reference, slot, pose, true, false);
            try {
                // A durable claim is never recycled, even if the following manifest write fails.
                manifest.claimSlot(slot, reference.id());
                manifest.put(entry);
                manifest.persist();
                return activate(entry, level, true);
            } catch (IOException | RuntimeException failure) {
                AcademyCraft.LOGGER.error("Cannot allocate native structure slot {}; retaining its claim", slot, failure);
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    @Override
    public @NonNull Optional<StructureHandle> resolve(@NonNull StructureRef reference) {
        requireThread();
        var entry = exactEntry(reference);
        if (entry.isEmpty()) return Optional.empty();
        return Optional.ofNullable(loaded.get(reference.id()));
    }

    @Override
    public @NonNull Optional<StructureHandle> load(@NonNull StructureRef reference) {
        requireThread();
        if (!enabled) return Optional.empty();
        requireRunning();
        if (physicsStepping) throw new IllegalStateException("Cannot load during a physics step");
        var found = exactEntry(reference);
        if (found.isEmpty()) return Optional.empty();
        var current = loaded.get(reference.id());
        if (current != null) return Optional.of(current);
        var entry = found.get();
        if (entry.quarantined() || manifest.hasRecovery(entry.slot())
                || !manifest.ownsSlot(entry.slot(), reference.id())
                || server.getLevel(ResourceKey.create(Registries.DIMENSION, reference.dimension())) == null) {
            return Optional.empty();
        }
        var level = server.getLevel(NativeStructureDimensions.slotKey(entry.slot()));
        if (level == null || NativeStructureStorageErrors.failed(level)) return Optional.empty();
        try {
            var active = entry.withAvailability(true, false);
            manifest.put(active);
            manifest.persist();
            return activate(active, level, false);
        } catch (IOException | RuntimeException failure) {
            manifest.put(entry);
            dirty = true;
            persistIndex();
            AcademyCraft.LOGGER.error("Cannot load native structure {}", reference, failure);
            return Optional.empty();
        }
    }

    private Optional<StructureHandle> activate(Entry entry, ServerLevel level, boolean freshAllocation) {
        var handle = new Handle(entry.reference(), entry.slot(), level, freshAllocation);
        // Chunk loading may execute queued server tasks; publish LOADING before that reentrancy.
        loaded.put(entry.reference().id(), handle);
        try {
            for (var chunk : CHUNKS) {
                NativeStructureTickets.acquire(level, chunk);
                handle.tickets.add(chunk);
                level.getChunk(chunk.x(), chunk.z());
            }
            return Optional.of(handle);
        } catch (RuntimeException failure) {
            loaded.remove(entry.reference().id(), handle);
            handle.state = StructureLifecycle.UNLOADED;
            handle.releaseTickets();
            throw failure;
        }
    }

    @Override
    public boolean unload(@NonNull StructureRef reference) {
        requireThread();
        if (stopping || physicsStepping) return false;
        if (exactEntry(reference).isEmpty()) return false;
        var handle = loaded.get(reference.id());
        if (handle == null || handle.writing || handle.saving || handle.closing
                || handle.state == StructureLifecycle.RECOVERY_REQUIRED) return false;
        handle.closing = true;
        try {
            // Return carried items and stop viewers before the final storage save. Close callbacks
            // cannot reopen this structure or reenter a write/unload while the gate is held.
            NativeStructureChestSessions.closeStructure(server, reference);
            NativeStructureMiningSessions.closeStructure(server, reference);
            if (!saveHandle(handle)) return false;
            var before = manifest.get(reference.id()).orElseThrow();
            try {
                manifest.put(before.withAvailability(false, false));
                manifest.persist();
            } catch (IOException | RuntimeException failure) {
                manifest.put(before);
                AcademyCraft.LOGGER.error("Native structure unload refused after save failure: {}", reference, failure);
                return false;
            }
            handle.state = StructureLifecycle.UNLOADED;
            physics.invalidate(reference);
            handle.releaseTickets();
            loaded.remove(reference.id());
            return true;
        } finally {
            handle.closing = false;
        }
    }

    /** Flushes vanilla chunks/entities and our index during a normal running server session. */
    public boolean save(StructureRef reference) {
        requireThread();
        if (stopping || physicsStepping) return false;
        if (exactEntry(reference).isEmpty()) return false;
        var handle = loaded.get(reference.id());
        if (handle == null || handle.closing) return false;
        return saveHandle(handle);
    }

    /**
     * Releases the permanent slot of an unloaded, empty, unattached structure. This is the only
     * path that can reuse container capacity. The storage is verified empty and saved before the
     * index entry is removed; the owner marker is deleted last, so an interrupted release can
     * only leak a claim, never resurrect content. Loaded, quarantined, recovering, physically
     * attached or non-empty structures are refused without changes.
     */
    public boolean discardEmpty(StructureRef reference) {
        requireThread();
        if (!enabled || closed || stopping || physicsStepping) return false;
        Objects.requireNonNull(reference, "reference");
        var entry = exactEntry(reference).orElse(null);
        if (entry == null || entry.quarantined() || entry.physicsAttachment() != null) return false;
        if (manifest.hasRecovery(entry.slot()) || !manifest.ownsSlot(entry.slot(), reference.id())) return false;
        // A loaded handle keeps the structure interactive; discarding requires an explicit unload.
        if (loaded.containsKey(reference.id())) return false;
        var level = server.getLevel(NativeStructureDimensions.slotKey(entry.slot()));
        if (level == null || NativeStructureStorageErrors.failed(level)) return false;
        try {
            if (hasContents(level)) return false;
            var area = new BoundingBox(-32, level.getMinY(), -32,
                    31, level.getMaxY(), 31);
            level.getBlockTicks().clearArea(area);
            level.getFluidTicks().clearArea(area);
            level.save(null, true, false);
            if (NativeStructureStorageErrors.failed(level) || hasContents(level)) return false;
            manifest.removeEntry(reference.id());
            manifest.releaseSlot(entry.slot(), reference.id());
            AcademyCraft.LOGGER.info("Released empty native structure slot {} for {}", entry.slot(), reference);
            return true;
        } catch (IOException | RuntimeException failure) {
            AcademyCraft.LOGGER.error("Cannot release empty native structure slot: {}", reference, failure);
            return false;
        }
    }

    private boolean saveHandle(Handle handle) {
        var reference = handle.reference;
        if (handle.writing || handle.saving
                || NativeStructureStorageErrors.failed(handle.level)) return false;
        handle.refresh();
        if (handle.state != StructureLifecycle.ACTIVE) return false;
        handle.saving = true;
        try {
            flushRecovery();
            handle.level.save(null, true, false);
            if (NativeStructureStorageErrors.failed(handle.level)) {
                handle.quarantine(new BlockStructureTransferState(false),
                        new IllegalStateException("Vanilla reported a native storage I/O failure"));
                return false;
            }
            manifest.persist();
            dirty = false;
            return true;
        } catch (IOException | RuntimeException failure) {
            AcademyCraft.LOGGER.error("Native structure save failed: {}", reference, failure);
            return false;
        } finally {
            handle.saving = false;
        }
    }

    /** Internal diagnostics only: public world access never exposes the storage level or live BE. */
    public Optional<ServerLevel> storageLevel(StructureRef reference) {
        requireThread();
        return exactEntry(reference).map(entry -> server.getLevel(NativeStructureDimensions.slotKey(entry.slot())));
    }

    public StructurePhysicsRegion openPhysicsRegion(ServerLevel host, AABB bounds) {
        requireRunning();
        if (physicsStepping) throw new IllegalStateException("Cannot open a region during a physics step");
        return physics.open(host, bounds);
    }

    public Optional<StructurePhysicsRegion> activePhysicsRegion(ServerLevel host, StructureRef reference) {
        requireThread();
        return closed || stopping ? Optional.empty() : physics.activeRegion(host, reference);
    }

    public Optional<StructurePhysicsRegion> attachedPhysicsRegion(ServerLevel host, StructureRef reference) {
        requireThread();
        return closed || stopping ? Optional.empty() : physics.attachedRegion(host, reference);
    }

    public Optional<AABB> savedPhysicsRegionBounds(ServerLevel host) {
        requireThread();
        return physics.savedRegionBounds(host);
    }

    public List<StructurePhysicsRegionInfo> savedPhysicsRegions(ServerLevel host) {
        requireThread();
        return physics.savedRegions(host);
    }

    public StructurePhysicsRegion resumePhysicsRegion(ServerLevel host) {
        requireRunning();
        if (physicsStepping) throw new IllegalStateException("Cannot resume a region during a physics step");
        return physics.resume(host);
    }

    public StructurePhysicsRegion resumePhysicsRegion(ServerLevel host, UUID regionId) {
        requireRunning();
        if (physicsStepping) throw new IllegalStateException("Cannot resume a region during a physics step");
        return physics.resume(host, Objects.requireNonNull(regionId, "regionId"));
    }

    /** Explicit whole-cohort recovery; ordinary resume continues to reject failed checkpoints. */
    public NativeStructurePhysics.Recovery recoverPhysicsRegion(ServerLevel host, UUID regionId) {
        requireRunning();
        if (physicsStepping) throw new IllegalStateException("Cannot recover a region during a physics step");
        return physics.recover(host, Objects.requireNonNull(regionId, "regionId"));
    }

    /**
     * Commits only after the physics owner has built a complete, unpublished candidate world.
     * This guarded metadata operation never touches block storage or emits drops.
     */
    public void commitRecoveredPhysicsRegion(ServerLevel host, UUID regionId, List<Entry> expected,
                                              List<Entry> replacements) throws IOException {
        requireRunning();
        if (!physicsStepping || !manifest.healthy()) throw new IllegalStateException("Missing physics recovery guard");
        if (!savedPhysicsEntries(host, regionId).equals(expected)
                || expected.isEmpty() || expected.size() != replacements.size()) {
            throw new IllegalStateException("Saved physics cohort changed during recovery");
        }
        if (expected.stream().allMatch(entry -> entry.requirePhysicsAttachment().resumeAllowed())) {
            throw new IllegalStateException("Only failed physics checkpoints can be recovered");
        }
        var replacementById = new LinkedHashMap<UUID, Entry>();
        for (var replacement : replacements) {
            if (replacementById.putIfAbsent(replacement.reference().id(), replacement) != null) {
                throw new IllegalArgumentException("Duplicate physics recovery member");
            }
        }
        AABB recoveredBounds = null;
        for (var before : expected) {
            var replacement = replacementById.get(before.reference().id());
            var handle = loaded.get(before.reference().id());
            if (replacement == null || handle == null || !physicsAvailable(handle)
                    || !before.active() || before.quarantined() || !before.pose().equals(handle.pose())
                    || !before.withPhysicsAttachment(replacement.physicsAttachment()).equals(replacement)) {
                throw new IllegalStateException("Recovery must preserve the complete active cohort and its content identity");
            }
            var attachment = replacement.requirePhysicsAttachment();
            if (!attachment.regionId().equals(regionId) || !attachment.resumeAllowed()) {
                throw new IllegalArgumentException("Recovery cannot transfer a region identity");
            }
            if (recoveredBounds != null && !recoveredBounds.equals(attachment.bounds())) {
                throw new IllegalArgumentException("Recovered cohort has inconsistent bounds");
            }
            recoveredBounds = attachment.bounds();
            var motion = attachment.motion();
            if (motion != null && (motion.linearVelocity().lengthSqr() != 0 || motion.angularVelocity().lengthSqr() != 0)) {
                throw new IllegalArgumentException("Recovery cannot replay failed kinetic energy");
            }
        }
        manifest.replaceAllAtomically(expected, replacements);
        for (var entry : expected) invalidateInteractionHistory(entry.reference());
        // Retain any pre-existing dirty/recovery work; ordinary checkpoints may flush it later.
    }

    public boolean discardSavedPhysicsRegion(ServerLevel host) {
        requireRunning();
        if (physicsStepping) throw new IllegalStateException("Cannot discard a region during a physics step");
        return physics.discardSaved(host);
    }

    public boolean discardSavedPhysicsRegion(ServerLevel host, UUID regionId) {
        requireRunning();
        if (physicsStepping) throw new IllegalStateException("Cannot discard a region during a physics step");
        return physics.discardSaved(host, Objects.requireNonNull(regionId, "regionId"));
    }

    /** All reservations, including inactive structures and hosts with no live physics region. */
    public List<Entry> savedPhysicsEntries() {
        requireThread();
        return manifest.entries().stream().filter(entry -> entry.physicsAttachment() != null).toList();
    }

    /** Detached persistence observations; reading these never opens a library or loads a chunk. */
    public List<Entry> savedPhysicsEntries(ServerLevel host) {
        requireThread();
        if (host.getServer() != server || server.getLevel(host.dimension()) != host
                || NativeStructureDimensions.isStorageLevel(host.dimension())) {
            throw new IllegalArgumentException("Physics requires a live non-storage host");
        }
        return manifest.entries().stream().filter(entry -> entry.physicsAttachment() != null
                && entry.reference().dimension().equals(host.dimension().identifier())).toList();
    }

    public List<Entry> savedPhysicsEntries(ServerLevel host, UUID regionId) {
        Objects.requireNonNull(regionId, "regionId");
        return savedPhysicsEntries(host).stream()
                .filter(entry -> entry.requirePhysicsAttachment().regionId().equals(regionId)).toList();
    }

    /** Internal control publication. Disk flushing retains the same pose/motion pair. */
    public void setPhysicsAttachment(StructureRef reference, @Nullable NativeStructurePhysicsAttachment attachment) {
        requireThread();
        var entry = exactEntry(reference).orElseThrow(() -> new IllegalArgumentException("Unknown structure"));
        requirePhysicsMetadataMutable(entry);
        manifest.put(entry.withPhysicsAttachment(attachment));
        dirty = true;
    }

    /**
     * Atomically rebases every saved attachment of one region onto new bounds before a live
     * region adopts them. A diverged attachment, an unavailable member or a failed persist
     * refuses the whole change: the on-disk checkpoint and the in-memory index keep the
     * previous bounds.
     */
    public boolean rebindPhysicsAttachments(ServerLevel host, UUID regionId, AABB oldBounds, AABB newBounds) {
        requireThread();
        requireRunning();
        if (host.getServer() != server || server.getLevel(host.dimension()) != host
                || NativeStructureDimensions.isStorageLevel(host.dimension())) {
            throw new IllegalArgumentException("Physics requires a live non-storage host");
        }
        Objects.requireNonNull(regionId, "regionId");
        Objects.requireNonNull(oldBounds, "oldBounds");
        Objects.requireNonNull(newBounds, "newBounds");
        if (!manifest.healthy()) return false;
        var entries = savedPhysicsEntries(host, regionId);
        if (entries.isEmpty()) return true;
        var rebased = new ArrayList<Entry>(entries.size());
        for (var entry : entries) {
            requirePhysicsMetadataMutable(entry);
            var attachment = entry.requirePhysicsAttachment();
            if (!attachment.bounds().equals(oldBounds)) {
                throw new IllegalStateException("Region attachments diverged before a rebase");
            }
            rebased.add(entry.withPhysicsAttachment(new NativeStructurePhysicsAttachment(
                    regionId, newBounds, attachment.motion(), attachment.resumeAllowed())));
        }
        manifest.putAll(rebased);
        try {
            manifest.persist();
            dirty = false;
            return true;
        } catch (IOException | RuntimeException failure) {
            // Atomic replacement leaves the previous checkpoint intact on disk.
            manifest.putAll(entries);
            AcademyCraft.LOGGER.error("Physics region rebase persistence failed; previous bounds retained", failure);
            return false;
        }
    }

    /** Validate every member before changing any record, including unloaded members. */
    public void clearPhysicsAttachments(ServerLevel host, UUID regionId) {
        requireRunning();
        var entries = savedPhysicsEntries(host, regionId);
        for (var entry : entries) requirePhysicsMetadataMutable(entry);
        manifest.putAll(entries.stream().map(entry -> entry.withPhysicsAttachment(null)).toList());
        for (var entry : entries) invalidateInteractionHistory(entry.reference());
        if (!entries.isEmpty()) dirty = true;
    }

    private void requirePhysicsMetadataMutable(Entry entry) {
        requireRunning();
        if (physicsStepping) throw new IllegalStateException("Cannot change physics attachment during a step");
        var handle = loaded.get(entry.reference().id());
        if (handle != null && (handle.writing || handle.saving || handle.closing)) {
            throw new IllegalStateException("Cannot change physics attachment during a write, save or close");
        }
    }

    /** Failure can only revoke resumption; it never replaces the last coherent pose or velocity. */
    public void markPhysicsFailed(StructureRef reference) {
        requireThread();
        var entry = exactEntry(reference).orElse(null);
        if (entry == null || entry.physicsAttachment() == null || !entry.physicsAttachment().resumeAllowed()) return;
        manifest.put(entry.withPhysicsAttachment(entry.physicsAttachment().withResumeAllowed(false)));
        invalidateInteractionHistory(reference);
        dirty = true;
    }

    /** Internal physics gate; no storage or mutation ownership is transferred. */
    public boolean physicsAvailable(StructureHandle structure) {
        requireThread();
        if (stopping) return false;
        if (!(structure instanceof Handle handle) || loaded.get(handle.reference.id()) != handle) return false;
        handle.refresh();
        return handle.state == StructureLifecycle.ACTIVE && !handle.writing && !handle.saving && !handle.closing;
    }

    /** Shape callbacks may call mod APIs; keep the same exclusion boundary as a storage mutation. */
    public boolean beginPhysicsStep(List<StructureHandle> structures) {
        requireThread();
        if (stopping || physicsStepping || structures.stream().anyMatch(handle -> !physicsAvailable(handle))) return false;
        physicsStepping = true;
        return true;
    }

    public void endPhysicsStep(List<StructureHandle> structures) {
        requireThread();
        physicsStepping = false;
    }

    /** Only published, uninterrupted physical motion can reconcile an old network observation. */
    public Optional<StructurePose> previousPhysicalPose(StructureHit proposed) {
        requireThread();
        var handle = loaded.get(proposed.block().structure().id());
        if (handle == null || !handle.reference.equals(proposed.block().structure())
                || !handle.runtimeId.equals(proposed.runtimeId()) || !physics.historyAvailable(handle.reference)
                || !isPresented(handle.reference)) return Optional.empty();
        return handle.poseHistory.find(Integer.toUnsignedLong(server.getTickCount()), proposed.geometryRevision(),
                NativeStructureChanges.revision(handle.level)).map(NativeStructurePoseHistory.Frame::pose);
    }

    /** Attachment/teleport/failure boundaries cannot be crossed by a delayed click. */
    public void invalidateInteractionHistory(StructureRef reference) {
        requireThread();
        var handle = loaded.get(reference.id());
        if (handle != null && handle.reference.equals(reference)) handle.poseHistory.clear();
    }

    /** Validates the whole cohort before changing any manifest pose; no block/entity callbacks. */
    public void publishPhysicsPoses(Map<StructureHandle, StructurePose> poses,
                                   Map<StructureHandle, NativeStructurePhysicsAttachment> attachments) {
        requireThread();
        if (stopping || !physicsStepping || !manifest.healthy()) throw new IllegalStateException("Missing physics publication guard");
        if (!poses.keySet().equals(attachments.keySet())) throw new IllegalArgumentException("Incomplete physics cohort");
        var replacements = new ArrayList<Entry>();
        var moved = new ArrayList<Handle>();
        for (var entry : poses.entrySet()) {
            if (!physicsAvailable(entry.getKey()) || !physics.attached(entry.getKey().reference())
                    || ((Handle) entry.getKey()).geometryRevision == Long.MAX_VALUE) {
                throw new IllegalStateException("Structure became unavailable before physics publication");
            }
            Objects.requireNonNull(entry.getValue());
            var handle = (Handle) entry.getKey();
            var before = manifest.get(handle.reference.id()).orElseThrow();
            var attachment = Objects.requireNonNull(attachments.get(handle));
            if (before.physicsAttachment() == null
                    || !before.physicsAttachment().regionId().equals(attachment.regionId())
                    || !before.physicsAttachment().bounds().equals(attachment.bounds())) {
                throw new IllegalStateException("A physics step cannot transfer its region reservation");
            }
            replacements.add(before.withPose(entry.getValue())
                    .withPhysicsAttachment(attachment));
            if (!entry.getValue().equals(before.pose())) moved.add(handle);
        }
        manifest.putAll(replacements);
        moved.forEach(Handle::bumpPoseRevision);
        if (!replacements.isEmpty()) dirty = true;
    }

    /** Snapshot of current handles; does not activate unloaded structures. */
    public List<StructureHandle> activeStructures(ServerLevel host) {
        requireThread();
        if (host.getServer() != server) return List.of();
        var result = new ArrayList<StructureHandle>();
        for (var handle : loaded.values()) {
            handle.refresh();
            if (handle.state == StructureLifecycle.ACTIVE
                    && handle.reference.dimension().equals(host.dimension().identifier())) result.add(handle);
        }
        return List.copyOf(result);
    }

    public StructurePresentationStatus presentationStatus(StructureRef reference) {
        requireThread();
        var handle = loaded.get(reference.id());
        if (handle == null || !handle.reference.equals(reference)) return StructurePresentationStatus.NOT_ACTIVE;
        handle.refresh();
        return handle.state == StructureLifecycle.ACTIVE ? handle.presentation : StructurePresentationStatus.NOT_ACTIVE;
    }

    public boolean isPresented(StructureRef reference) {
        if (presentationStatus(reference) != StructurePresentationStatus.VISIBLE) return false;
        var handle = loaded.get(reference.id());
        return handle.projection != null && !handle.projection.isRemoved()
                && handle.projection.viewState().revision() == handle.geometryRevision();
    }

    /** A current projection is the bounded, complete content count used by the placement adapter. */
    public int presentedCellCount(StructureRef reference) {
        requireThread();
        if (!isPresented(reference)) return -1;
        return loaded.get(reference.id()).projection.view().cells().size();
    }

    /** Internal adapter guard. Callbacks cannot unload/save or start a second API write midway. */
    public boolean runInteraction(StructureRef reference, Runnable action) {
        return runGuarded(reference, action, true);
    }

    /** An adapter's failed outputs are evidence only; this runtime never retries their effects. */
    public boolean runInteraction(StructureRef reference, Runnable action, Supplier<CompoundTag> recoveryEvidence) {
        return runGuarded(reference, action, true, Objects.requireNonNull(recoveryEvidence, "recoveryEvidence"));
    }

    /** Inventory traffic has its own vanilla sync; it does not change geometric hit versions. */
    public boolean runMenuInteraction(StructureRef reference, Runnable action) {
        return runGuarded(reference, action, false);
    }

    /** Also valid from inside a guarded action; this query does not acquire a second write lock. */
    public boolean isAvailableForMenu(StructureRef reference) {
        requireThread();
        if (stopping) return false;
        var handle = loaded.get(reference.id());
        if (handle == null || !handle.reference.equals(reference) || handle.closing) return false;
        handle.refresh();
        return handle.state == StructureLifecycle.ACTIVE
                && handle.presentation == StructurePresentationStatus.VISIBLE
                && handle.projection != null && !handle.projection.isRemoved();
    }

    private boolean runGuarded(StructureRef reference, Runnable action, boolean changeGeometry) {
        return runGuarded(reference, action, changeGeometry, null);
    }

    private boolean runGuarded(StructureRef reference, Runnable action, boolean changeGeometry,
                               @Nullable Supplier<CompoundTag> recoveryEvidence) {
        requireThread();
        Objects.requireNonNull(action, "action");
        var handle = loaded.get(reference.id());
        if (handle == null || !handle.reference.equals(reference)
                || stopping || physicsStepping || handle.writing || handle.saving || handle.closing) return false;
        handle.refresh();
        if (handle.state != StructureLifecycle.ACTIVE) return false;
        handle.writing = true;
        try {
            action.run();
            if (changeGeometry) handle.bumpRevision();
            return true;
        } catch (RuntimeException | AssertionError | LinkageError failure) {
            // Vanilla callbacks can already have emitted effects; never replay/roll back an action.
            handle.quarantine(new BlockStructureTransferState(false), failure, recoveryEvidence);
            return false;
        } finally {
            handle.writing = false;
        }
    }

    private Optional<Entry> exactEntry(StructureRef reference) {
        Objects.requireNonNull(reference, "reference");
        if (!manifest.healthy() || !ID.equals(reference.backend())) return Optional.empty();
        return manifest.get(reference.id()).filter(entry -> entry.reference().equals(reference));
    }

    private void requireThread() {
        if (!server.isSameThread()) throw new IllegalStateException("Structure access requires the server thread");
        if (closed) throw new IllegalStateException("Structure backend belongs to a stopped server");
    }

    private void requireRunning() {
        requireThread();
        if (!enabled) throw new IllegalStateException("Native structure activation is disabled while Sable is installed");
        if (stopping) throw new IllegalStateException("Structure backend is stopping");
    }

    private static List<ChunkPos> chunks() {
        var result = new ArrayList<ChunkPos>();
        for (int x = -2; x < 2; x++) for (int z = -2; z < 2; z++) result.add(new ChunkPos(x, z));
        return List.copyOf(result);
    }

    private static boolean hasContents(ServerLevel level) {
        if (level.getAllEntities().iterator().hasNext()) return true;
        for (var position : CHUNKS) {
            var chunk = level.getChunk(position.x(), position.z());
            if (!chunk.getBlockEntities().isEmpty()) return true;
            for (var section : chunk.getSections()) if (!section.hasOnlyAir()) return true;
        }
        return false;
    }

    private void flushRecovery() throws IOException {
        for (var record : pendingRecovery.entrySet()) {
            var evidence = record.getValue().copy();
            var adapter = pendingAdapterRecovery.get(record.getKey());
            if (adapter != null) evidence.put("adapter_evidence",
                    Objects.requireNonNull(adapter.get(), "adapter recovery evidence").copy());
            manifest.persistRecovery(record.getKey(), evidence);
        }
        pendingRecovery.clear();
        pendingAdapterRecovery.clear();
    }

    private final class Handle implements StructureHandle, StructureWorldAccess {
        private final StructureRef reference;
        private final int slot;
        private final ServerLevel level;
        private final List<ChunkPos> tickets = new ArrayList<>();
        private final boolean freshAllocation;
        private final UUID runtimeId = UUID.randomUUID();
        private final NativeStructureViewCache viewCache = new NativeStructureViewCache();
        private final NativeStructurePoseHistory poseHistory = new NativeStructurePoseHistory();
        private NativeStructureProjectionEntity projection;
        private @Nullable StructurePose lastCarryPose;
        private StructurePresentationStatus presentation = StructurePresentationStatus.NOT_ACTIVE;
        private long geometryRevision;
        private long observedChanges;
        private StructureLifecycle state = StructureLifecycle.LOADING;
        private boolean writing;
        private boolean saving;
        private boolean closing;

        private Handle(StructureRef reference, int slot, ServerLevel level, boolean freshAllocation) {
            this.reference = reference;
            this.slot = slot;
            this.level = level;
            this.freshAllocation = freshAllocation;
        }

        @Override public @NonNull StructureRef reference() { requireThread(); return reference; }
        @Override public @NonNull StructureLifecycle lifecycle() { requireThread(); refresh(); return state; }
        @Override public @NonNull StructureWorldAccess world() { requireThread(); return this; }
        @Override public @NonNull UUID runtimeId() { requireThread(); return runtimeId; }
        @Override public long geometryRevision() {
            requireActive();
            long current = NativeStructureChanges.revision(level);
            if (current != observedChanges) {
                observedChanges = current;
                bumpRevision();
            }
            return geometryRevision;
        }

        private void bumpRevision() {
            poseHistory.clear();
            bumpPoseRevision();
        }

        private void bumpPoseRevision() {
            if (geometryRevision == Long.MAX_VALUE) throw new IllegalStateException("Structure revision exhausted");
            geometryRevision++;
        }

        private void discardProjection() {
            poseHistory.clear();
            if (projection != null) projection.discard();
            projection = null;
            lastCarryPose = null;
            presentation = StructurePresentationStatus.NOT_ACTIVE;
        }

        private void updateProjection() {
            refresh();
            if (state != StructureLifecycle.ACTIVE) { discardProjection(); return; }
            viewCache.refresh(level);
            var desired = viewCache.status();
            if (desired != StructurePresentationStatus.VISIBLE) {
                discardProjection();
                presentation = desired;
                return;
            }
            var host = server.getLevel(ResourceKey.create(Registries.DIMENSION, reference.dimension()));
            var pose = pose();
            var anchor = NativeStructureProjectionEntity.anchor(pose, viewCache.view());
            if (host == null || !hasChunkAt(host, BlockPos.containing(anchor))) {
                discardProjection();
                presentation = StructurePresentationStatus.HOST_UNAVAILABLE;
                return;
            }
            long revision = geometryRevision();
            if (projection == null || projection.isRemoved()) {
                projection = new NativeStructureProjectionEntity(host, reference, runtimeId, revision, pose, viewCache.view());
                if (!host.addFreshEntity(projection)) {
                    discardProjection();
                    presentation = StructurePresentationStatus.HOST_UNAVAILABLE;
                    return;
                }
                // A freshly admitted view establishes a new carrying baseline.
                lastCarryPose = null;
            } else {
                projection.updatePose(pose, revision);
                projection.setView(viewCache.view(), revision);
            }
            projection.setOpenChests(NativeStructureChestSessions.openPositions(server, reference, runtimeId));
            presentation = StructurePresentationStatus.VISIBLE;
            if (physics.historyAvailable(reference)) {
                poseHistory.remember(Integer.toUnsignedLong(server.getTickCount()), revision,
                        NativeStructureChanges.revision(level), pose);
            } else poseHistory.clear();
        }

        private void refresh() {
            if ((state == StructureLifecycle.LOADING || state == StructureLifecycle.ACTIVE)
                    && NativeStructureStorageErrors.failed(level)) {
                quarantine(new BlockStructureTransferState(false),
                        new IllegalStateException("Vanilla reported a native storage I/O failure"));
                return;
            }
            if (state != StructureLifecycle.LOADING) return;
            if (tickets.size() != CHUNKS.size()) return;
            for (var chunk : CHUNKS) {
                if (!level.isPositionTickingWithEntitiesLoaded(chunk.pack())) return;
            }
            if (freshAllocation && hasContents(level)) {
                quarantine(new BlockStructureTransferState(false),
                        new IllegalStateException("Previously occupied storage discovered after entity loading"));
                return;
            }
            state = StructureLifecycle.ACTIVE;
        }

        private void requireActive() {
            requireThread();
            refresh();
            if (state != StructureLifecycle.ACTIVE || loaded.get(reference.id()) != this) {
                throw new IllegalStateException("Structure handle is not active: " + state);
            }
        }

        @Override public @NonNull StructurePose pose() {
            requireActive();
            return manifest.get(reference.id()).orElseThrow().pose();
        }

        @Override public void setPose(@NonNull StructurePose pose) {
            requireRunning();
            requireActive();
            if (physicsStepping || physics.attached(reference)
                    || manifest.get(reference.id()).orElseThrow().physicsAttachment() != null) {
                throw new IllegalStateException("Detach or discard saved physics before directly changing its pose");
            }
            if (writing || saving || closing) throw new IllegalStateException("Cannot change pose during a write, save or close");
            Objects.requireNonNull(pose, "pose");
            if (pose.equals(pose())) return;
            manifest.put(new Entry(reference, slot, pose, true, false));
            bumpRevision();
            dirty = true;
        }

        private boolean outOfBounds(BlockPos position) {
            return !NativeStructureDimensions.contains(position) || level.isOutsideBuildHeight(position);
        }

        @Override public @NonNull StructureBlockData read(@NonNull BlockPos position) {
            requireActive();
            Objects.requireNonNull(position, "position");
            if (outOfBounds(position)) throw new IllegalArgumentException("Cell is outside the native container");
            return readCell(position);
        }

        private StructureBlockData readCell(BlockPos position) {
            var blockEntity = level.getBlockEntity(position);
            return new StructureBlockData(level.getBlockState(position), blockEntity == null ? null
                    : blockEntity.saveWithFullMetadata(level.registryAccess()));
        }

        @Override public @NonNull StructureWriteResult compareAndSet(@NonNull BlockPos position, @NonNull StructureBlockData expected,
                                                           @NonNull StructureBlockData replacement) {
            requireThread();
            Objects.requireNonNull(position, "position");
            Objects.requireNonNull(expected, "expected");
            Objects.requireNonNull(replacement, "replacement");
            position = position.immutable();
            refresh();
            if (state == StructureLifecycle.RECOVERY_REQUIRED) return StructureWriteResult.RECOVERY_REQUIRED;
            if (stopping || physicsStepping || writing || saving || closing || state != StructureLifecycle.ACTIVE || loaded.get(reference.id()) != this) {
                return StructureWriteResult.NOT_READY;
            }
            if (outOfBounds(position)) return StructureWriteResult.OUT_OF_BOUNDS;
            var before = readCell(position);
            if (!expected.equals(before)) return StructureWriteResult.CONFLICT;
            var data = replacement.blockEntityData();
            var beforeData = before.blockEntityData();
            if ((data != null && data.sizeInBytes() > MAX_BLOCK_ENTITY_BYTES)
                    || (beforeData != null && beforeData.sizeInBytes() > MAX_BLOCK_ENTITY_BYTES)) {
                throw new IllegalArgumentException("Block entity exceeds the native write budget");
            }
            var transfer = new BlockStructureTransferState(false);
            writing = true;
            try {
                try {
                    transfer.writeCell(level, position, replacement.state(), data, WRITE_FLAGS);
                    if (!transfer.matchesAfterImages(level)) throw new IllegalStateException("Native cell changed during write");
                } catch (RuntimeException failure) {
                    if (transfer.rollback(level, WRITE_FLAGS)) {
                        AcademyCraft.LOGGER.warn("Native cell write rejected at {} in {}", position, reference, failure);
                        return StructureWriteResult.REJECTED;
                    }
                    quarantine(transfer, failure);
                    return StructureWriteResult.RECOVERY_REQUIRED;
                }
                // The live level now owns the change. Callbacks may transform it, never resurrect old data.
                bumpRevision();
                try {
                    if (!expected.state().equals(replacement.state())
                            && level.getBlockState(position).equals(replacement.state())) {
                        replacement.state().onPlace(level, position, expected.state(), false);
                    }
                    level.updateNeighborsAt(position, level.getBlockState(position).getBlock());
                    level.updateNeighbourForOutputSignal(position, replacement.state().getBlock());
                } catch (RuntimeException failure) {
                    quarantine(transfer, failure);
                    return StructureWriteResult.RECOVERY_REQUIRED;
                }
                return StructureWriteResult.APPLIED;
            } finally {
                writing = false;
            }
        }

        private void quarantine(BlockStructureTransferState transfer, RuntimeException failure) {
            quarantine(transfer, failure, null);
        }

        private void quarantine(BlockStructureTransferState transfer, Throwable failure,
                                @Nullable Supplier<CompoundTag> recoveryEvidence) {
            state = StructureLifecycle.RECOVERY_REQUIRED;
            physics.invalidate(reference);
            // Retain adapter-owned outputs before even projection removal invokes mod callbacks.
            if (recoveryEvidence != null) pendingAdapterRecovery.put(slot, recoveryEvidence);
            pendingRecovery.putIfAbsent(slot, new CompoundTag());
            try { discardProjection(); }
            catch (RuntimeException | AssertionError | LinkageError discardFailure) { failure.addSuppressed(discardFailure); }
            var entry = manifest.get(reference.id()).orElseThrow();
            var attachment = entry.physicsAttachment();
            manifest.put(entry.withAvailability(true, true).withPhysicsAttachment(
                    attachment == null ? null : attachment.withResumeAllowed(false)));
            dirty = true;
            // Failed encoding must retain the only owner of already split inventory items.
            try {
                var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
                transfer.save(output);
                pendingRecovery.put(slot, output.buildResult());
                flushRecovery();
            } catch (IOException | RuntimeException | AssertionError | LinkageError saveFailure) { failure.addSuppressed(saveFailure); }
            try { manifest.persist(); }
            catch (IOException | RuntimeException | AssertionError | LinkageError saveFailure) { failure.addSuppressed(saveFailure); }
            AcademyCraft.LOGGER.error("Native structure quarantined; recovery data retained: {}", reference, failure);
        }

        private void releaseTickets() {
            discardProjection();
            for (var chunk : tickets) NativeStructureTickets.release(level, chunk);
            tickets.clear();
        }
    }

    @SubscribeEvent public static void started(ServerStartedEvent event) {
        if (!StructureBackendRouter.nativeEnabled(event.getServer())) return;
        var runtime = backend(event.getServer());
        for (var entry : runtime.manifest.entries()) if (entry.active()) runtime.load(entry.reference());
        for (var level : event.getServer().getAllLevels()) {
            if (!NativeStructureDimensions.isStorageLevel(level.dimension())) runtime.resumeSavedPhysicsRegions(level);
        }
    }

    /** Restores saved physics islands after a normal restart; H/R/jet no longer see a static shell. */
    public int resumeSavedPhysicsRegions(ServerLevel host) {
        requireThread();
        if (!enabled || stopping) return 0;
        int resumed = 0;
        for (var saved : physics.savedRegions(host)) {
            if (!saved.resumeAllowed()) {
                pendingPhysicsRecovery.putIfAbsent(saved.id(), new PhysicsStartupRecovery(host, 0));
                continue;
            }
            try {
                physics.resume(host, saved.id());
                resumed++;
            } catch (IllegalStateException alreadyOpenOrUnavailable) {
                if (alreadyOpenOrUnavailable.getMessage() != null
                        && alreadyOpenOrUnavailable.getMessage().contains("already open")) continue;
                AcademyCraft.LOGGER.warn("Could not resume saved physics region {} in {}",
                        saved.id(), host.dimension().identifier(), alreadyOpenOrUnavailable);
            }
        }
        if (resumed > 0) AcademyCraft.LOGGER.info("Resumed {} saved physics region(s) in {}", resumed,
                host.dimension().identifier());
        return resumed;
    }

    private record PhysicsStartupRecovery(ServerLevel host, int attempts) {}

    private void recoverStartupPhysicsRegions() {
        if (stopping || pendingPhysicsRecovery.isEmpty() || server.getTickCount() % 20 != 0) return;
        for (var entry : List.copyOf(pendingPhysicsRecovery.entrySet())) {
            var id = entry.getKey();
            var pending = entry.getValue();
            // Far-away saved bodies may not have host chunks until a player visits much later.
            // Back off instead of abandoning that startup checkpoint or forcing chunk tickets.
            if (pending.attempts() >= 30 && server.getTickCount() % 200 != 0) continue;
            var pendingHost = pending.host();
            var result = physics.recover(pendingHost, id);
            if (result.status() == NativeStructurePhysics.RecoveryStatus.WAITING) {
                pendingPhysicsRecovery.put(id, new PhysicsStartupRecovery(pendingHost, Math.min(30, pending.attempts() + 1)));
                if (pending.attempts() == 29) AcademyCraft.LOGGER.info(
                        "Physics region {} is still waiting for recovery readiness; retrying every 200 ticks: {}",
                        id, result.diagnostic());
                continue;
            }
            pendingPhysicsRecovery.remove(id);
            if (result.status() == NativeStructurePhysics.RecoveryStatus.RECOVERED) {
                AcademyCraft.LOGGER.info("Recovered failed physics region {} in {} with zero velocity",
                        id, pendingHost.dimension().identifier());
            } else {
                AcademyCraft.LOGGER.warn("Failed physics region {} retained after startup recovery: {} ({})",
                        id, result.status(), result.diagnostic());
            }
        }
    }

    @SubscribeEvent public static void controllerLeft(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) invalidateController(level, event.getEntity());
    }

    @SubscribeEvent public static void controllerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity().level() instanceof ServerLevel level) invalidateController(level, event.getEntity());
    }

    private static void invalidateController(ServerLevel level, Entity controller) {
        NativeStructureRuntime runtime;
        // Lifecycle observation must never initialize a backend, load native code or allocate storage.
        synchronized (SERVERS) { runtime = SERVERS.get(level.getServer()); }
        if (runtime != null && !runtime.closed) runtime.physics.invalidateController(controller);
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        NativeStructureRuntime runtime;
        synchronized (SERVERS) { runtime = SERVERS.get(event.getServer()); }
        if (runtime == null || runtime.closed || !runtime.enabled) return;
        runtime.recoverStartupPhysicsRegions();
        runtime.physics.tick();
        NativeStructureChestSessions.tick(event.getServer());
        for (var handle : List.copyOf(runtime.loaded.values())) {
            handle.updateProjection();
            runtime.carryStandingEntities(handle);
        }
        NativeStructureMiningSessions.tick(event.getServer());
        if (runtime.dirty && event.getServer().getTickCount() % 100 == 0) runtime.persistIndex();
    }

    /**
     * Carries entities standing on a view with the published structure motion. The contact point
     * is mapped through the previous pose into local grid coordinates and back through the new
     * pose, so rotation and translation both move the rider correctly; the pose origin itself is
     * not a contact and can sweep far when the body rotates around a distant local center of mass.
     */
    private void carryStandingEntities(Handle handle) {
        var projection = handle.projection;
        if (projection == null || projection.isRemoved()) {
            handle.lastCarryPose = null;
            return;
        }
        var level = projection.level();
        if (!(level instanceof ServerLevel)) return;
        var pose = projection.viewState().pose();
        var previous = handle.lastCarryPose;
        handle.lastCarryPose = pose;
        if (previous == null || !projection.hasCollision()) return;
        var query = projection.getBoundingBox().inflate(CARRY_RECOVERY_TOLERANCE);
        for (var entity : level.getEntities(projection, query, entity -> entity != projection && entity.isAlive()
                && !entity.isPassenger() && !entity.isSpectator() && !entity.noPhysics)) {
            carryEntity(projection, previous, pose, entity);
        }
    }

    private static void carryEntity(NativeStructureProjectionEntity projection, StructurePose previous,
                                    StructurePose pose, Entity entity) {
        var surface = projection.supportSurfaceY(entity.getBoundingBox(), CARRY_SUPPORT_TOLERANCE);
        if (surface.isEmpty()) {
            // A fast projectile must not pick up an entity that merely swept inside the top-face
            // recovery gap; that is an impact, not a rider. Recovery carry is for slow lifts.
            if (pose.worldOrigin().distanceToSqr(previous.worldOrigin()) > 0.25) return;
            surface = projection.supportSurfaceY(entity.getBoundingBox(), CARRY_RECOVERY_TOLERANCE);
            if (surface.isEmpty()) return;
        }
        var feet = entity.getBoundingBox();
        var contact = new Vec3((feet.minX + feet.maxX) / 2.0, surface.getAsDouble(),
                (feet.minZ + feet.maxZ) / 2.0);
        var movement = pose.localToWorldPoint(previous.worldToLocalPoint(contact)).subtract(contact);
        if (movement.lengthSqr() <= 1.0E-12) return;
        var previousPosition = entity.position();
        BlockStructureCollisionRuntime.runIgnoring(projection, () -> entity.move(MoverType.SHULKER_BOX, movement));
        var corrected = projection.supportSurfaceY(entity.getBoundingBox(), CARRY_RECOVERY_TOLERANCE);
        if (corrected.isEmpty()) return;
        var correction = corrected.getAsDouble() - entity.getBoundingBox().minY;
        if (Math.abs(correction) > CARRY_ALIGNMENT_EPSILON) {
            var correctionMovement = new Vec3(0.0, correction, 0.0);
            BlockStructureCollisionRuntime.runIgnoring(projection,
                    () -> entity.move(MoverType.SHULKER_BOX, correctionMovement));
        }
        var alignmentError = corrected.getAsDouble() - entity.getBoundingBox().minY;
        if (Math.abs(alignmentError) > CARRY_ALIGNMENT_EPSILON) return;
        var carriedMovement = entity.position().subtract(previousPosition);
        var velocity = entity.getDeltaMovement();
        if (velocity.y < 0.0) entity.setDeltaMovement(velocity.x, 0.0, velocity.z);
        entity.setOnGroundWithMovement(true, carriedMovement);
        entity.resetFallDistance();
        entity.hurtMarked = true;
    }

    private void persistIndex() {
        if (!enabled) return;
        boolean recoverySaved = false;
        try { flushRecovery(); recoverySaved = true; }
        catch (IOException | RuntimeException failure) {
            AcademyCraft.LOGGER.error("Native structure recovery save failed; retaining in-memory evidence", failure);
        }
        try { manifest.persist(); dirty = !recoverySaved; }
        catch (IOException | RuntimeException failure) {
            AcademyCraft.LOGGER.error("Native structure metadata save failed; retaining in-memory data", failure);
        }
    }

    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        NativeStructureRuntime runtime;
        synchronized (SERVERS) { runtime = SERVERS.get(event.getServer()); }
        if (runtime != null) {
            runtime.stopping = true;
            // Seal the whole cohort before any menu-close callback can invoke another control.
            for (var handle : runtime.loaded.values()) handle.closing = true;
            for (var handle : List.copyOf(runtime.loaded.values())) {
                NativeStructureChestSessions.closeStructure(event.getServer(), handle.reference);
                NativeStructureMiningSessions.closeStructure(event.getServer(), handle.reference);
            }
            // Manager shutdown releases native resources without discarding persisted attachments.
            // Their last coherent pose/motion pairs were published together before this boundary.
            try { runtime.physics.close(); }
            catch (RuntimeException | AssertionError | LinkageError failure) {
                AcademyCraft.LOGGER.error("Native physics shutdown failed; retaining ownership for the final close", failure);
            }
            if (runtime.manifest.healthy()) runtime.persistIndex();
        }
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        NativeStructureRuntime runtime;
        synchronized (SERVERS) { runtime = SERVERS.remove(event.getServer()); }
        if (runtime != null) {
            // Vanilla's final chunk/entity flush happens after ServerStoppingEvent.
            try { runtime.physics.close(); }
            catch (RuntimeException | AssertionError | LinkageError failure) {
                AcademyCraft.LOGGER.error("Native physics final close failed", failure);
            }
            // Retain any failure it reported before disposing the session latch.
            for (var handle : runtime.loaded.values()) handle.refresh();
            // A deactivated slot can still be included in vanilla's final flush.
            for (var entry : runtime.manifest.entries()) {
                var level = event.getServer().getLevel(NativeStructureDimensions.slotKey(entry.slot()));
                if (!entry.quarantined() && level != null && NativeStructureStorageErrors.failed(level)) {
                    var attachment = entry.physicsAttachment();
                    runtime.manifest.put(entry.withAvailability(entry.active(), true).withPhysicsAttachment(
                            attachment == null ? null : attachment.withResumeAllowed(false)));
                    var evidence = new CompoundTag();
                    evidence.putString("reason", "vanilla_storage_failure_after_deactivation");
                    evidence.putString("structure_id", entry.reference().id().toString());
                    runtime.pendingRecovery.put(entry.slot(), evidence);
                    runtime.dirty = true;
                }
            }
            if (runtime.dirty && runtime.manifest.healthy()) runtime.persistIndex();
            runtime.closed = true;
            for (var handle : runtime.loaded.values()) {
                handle.state = StructureLifecycle.UNLOADED;
                handle.discardProjection();
            }
            runtime.loaded.clear();
        }
        NativeStructureStorageErrors.clear(event.getServer());
        for (int slot = 0; slot < NativeStructureDimensions.SLOT_COUNT; slot++) {
            var level = event.getServer().getLevel(NativeStructureDimensions.slotKey(slot));
            if (level != null) NativeStructureChanges.clear(level);
        }
    }
}
