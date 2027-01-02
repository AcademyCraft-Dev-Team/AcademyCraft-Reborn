package org.academy.internal.common.structure.sable;

import org.academy.api.common.util.BlockUpdateFlags;
import org.academy.api.common.util.ScopedBinding;
import org.academy.api.common.data.TagValues;
import org.academy.internal.common.structure.sable.reflect.api.companion.math.BoundingBox3i;
import org.academy.internal.common.structure.sable.reflect.api.api.sublevel.ServerSubLevelContainer;
import org.academy.internal.common.structure.sable.reflect.api.api.sublevel.SubLevelContainer;
import org.academy.internal.common.structure.sable.reflect.api.companion.math.Pose3d;
import org.academy.internal.common.structure.sable.reflect.api.physics.config.block_properties.PhysicsBlockPropertyHelper;
import org.academy.internal.common.structure.sable.reflect.api.sublevel.ServerSubLevel;
import org.academy.internal.common.structure.sable.reflect.api.sublevel.plot.LevelPlot;
import org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.StructureCaptureRequest;
import org.academy.api.common.structure.StructureHandle;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureWriteResult;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.structure.transaction.CaptureCheckpointPolicy;
import org.academy.internal.common.structure.transaction.CaptureTarget;
import org.academy.internal.common.structure.transaction.StructureCellPayload;
import org.academy.internal.common.structure.transaction.PayloadIsolation;
import org.academy.api.common.structure.StructureBlockData;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class SableStructureTransactions implements CaptureTarget {
    private static final int WRITE_FLAGS = BlockUpdateFlags.UPDATE_SKIP_ON_PLACE
            | BlockUpdateFlags.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;

    private static final int PREFABRICATED_SPAN = StructureCaptureRequest.MAXIMUM_SPAN;

    private final MinecraftServer server;

    public SableStructureTransactions(MinecraftServer server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    @Override
    public ResourceLocation backendId() {
        return StructureBackendRouter.SABLE_ID;
    }

    @Override
    public @Nullable String rejectionDetail(ServerLevel host, BlockPos position, BlockState state,
                                             @Nullable BlockEntity blockEntity) {
        return SableCaptureAdmission.rejectionDetail(host, position, state, blockEntity);
    }

    @Override
    public boolean canSeed(ServerLevel host, BlockPos position, BlockState state) {
        return SableCaptureAdmission.seedable(!state.getCollisionShape(host, position).isEmpty(),
                PhysicsBlockPropertyHelper.getMass(host, position, state));
    }

    @Override
    public Optional<StructureRef> allocate(ServerLevel host, BlockPos origin, BlockPos seedOffset, BlockState seedState) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(seedOffset, "seedOffset");
        Objects.requireNonNull(seedState, "seedState");
        SableStructureAccess.requireThread(server);
        var container = SubLevelContainer.getContainer(host);
        if (container == null) return Optional.empty();
        ServerSubLevel ship = null;
        try {

            var position = new Vector3d(origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5);
            var pose = Pose3d.create(position, new Quaterniond(), new Vector3d(), new Vector3d(1.0, 1.0, 1.0));
            var allocated = SableContainerGuard.containerAllocation("sable.capture.allocate",
                    () -> container.allocateNewSubLevel(pose)).orElse(null);
            if (!(allocated instanceof ServerSubLevel serverSubLevel)) return Optional.empty();
            ship = serverSubLevel;
            var plot = ship.getPlot();
            var plotOrigin = plot.getCenterBlock();
            ship.logicalPose().rotationPoint().set(plotOrigin.getX() + 0.5, plotOrigin.getY() + 0.5,
                    plotOrigin.getZ() + 0.5);
            prepareChunks(plot, plotOrigin);
            var reference = new StructureRef(ship.getUniqueId(), host.dimension().location(),
                    StructureBackendRouter.SABLE_ID, 0);

            if (writeCell(reference, seedOffset, seedState) != StructureWriteResult.APPLIED) {
                AcademyCraft.LOGGER.error("Sable capture could not seed its allocated ship for origin {}", origin);
                removeQuietly(container, ship);
                return Optional.empty();
            }
            if (!alignCaptureGrid(ship, origin)) {
                removeQuietly(container, ship);
                return Optional.empty();
            }
            return Optional.of(reference);
        } catch (RuntimeException | LinkageError failure) {
            AcademyCraft.LOGGER.error("Sable capture allocation failed for origin {}", origin, failure);
            if (ship != null) removeQuietly(container, ship);
            return Optional.empty();
        }
    }

    @Override
    public double estimateMass(ServerLevel host, List<BlockPos> positions) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(positions, "positions");
        SableStructureAccess.requireThread(server);
        double mass = 0.0;
        for (var position : positions) {
            mass += PhysicsBlockPropertyHelper.getMass(host, position, host.getBlockState(position));
        }
        return Double.isFinite(mass) ? mass : Double.NaN;
    }

    @Override
    public int cellBudget() {
        return StructureCaptureRequest.MAXIMUM_BLOCKS;
    }

    @Override
    public Optional<List<RestorationCell>> restorationCells(StructureRef target) {
        var ship = ship(target);
        if (ship == null || SableContainerGuard.inContainerTick()
                || SableStructureJoints.hasAny(ship.getLevel(), ship)
                || ship.getPlot().getBlockEntityActors().iterator().hasNext()
                || !ship.getPlot().getContraptions().isEmpty()) return Optional.empty();
        var plot = ship.getPlot();
        var bounds = plot.getBoundingBox();
        if (bounds == null || bounds.volume() <= 0 || bounds.volume() > 32768) return Optional.empty();
        var cells = new ArrayList<RestorationCell>();
        var seen = new java.util.HashSet<ChunkPos>();
        var sections = ship.getLevel().entityManager.sectionStorage;
        for (var position : BlockPos.betweenClosed(bounds.minX(), bounds.minY(), bounds.minZ(),
                bounds.maxX(), bounds.maxY(), bounds.maxZ())) {
            var chunk = chunk(plot, position);
            if (chunk == null) return Optional.empty();
            if (seen.add(chunk.getPos()) && sections.getExistingSectionsInChunk(chunk.getPos().toLong())
                    .anyMatch(section -> section.getEntities().anyMatch(entity -> !entity.isRemoved()))) return Optional.empty();
            var state = chunk.getBlockState(position);
            if (state.isAir()) continue;
            if (StructureCellPayload.rejection(ship.getLevel(), position, state, chunk.getBlockEntity(position)) != null
                    || cells.size() >= StructureCaptureRequest.MAXIMUM_BLOCKS) return Optional.empty();
            cells.add(new RestorationCell(position.subtract(plot.getCenterBlock()), StructureCellPayload.read(ship.getLevel(), position)));
        }
        return cells.isEmpty() ? Optional.empty() : Optional.of(List.copyOf(cells));
    }

    @Override
    public Optional<net.minecraft.nbt.CompoundTag> restorationEvidence(StructureRef target) {
        var ship = ship(target);
        if (ship == null || SableContainerGuard.inContainerTick()) return Optional.empty();
        var tag = new net.minecraft.nbt.CompoundTag();
        var grid = container(target.dimension());
        tag.putInt("plot_x", ship.getPlot().plotPos().x - grid.originX());
        tag.putInt("plot_z", ship.getPlot().plotPos().z - grid.originZ());
        var pointer = ship.getLastSerializationPointer();
        tag.putBoolean("saved", pointer != null);
        if (pointer != null) {
            tag.putInt("chunk_x", pointer.chunkPos().x);
            tag.putInt("chunk_z", pointer.chunkPos().z);
            tag.putInt("storage", pointer.storageIndex());
            tag.putInt("slot", pointer.subLevelIndex());
        }
        return Optional.of(tag);
    }

    @Override
    public boolean retireRestored(StructureRef target, net.minecraft.nbt.CompoundTag evidence) {
        return retireSource(target, evidence, true) == SableRetirementStatus.RETIRED;
    }

    public boolean retireRemoved(StructureRef target, net.minecraft.nbt.CompoundTag evidence) {
        return retireRemovedStatus(target, evidence) == SableRetirementStatus.RETIRED;
    }

    public SableRetirementStatus retireRemovedStatus(StructureRef target, net.minecraft.nbt.CompoundTag evidence) {
        return retireSource(target, evidence, false);
    }

    private SableRetirementStatus retireSource(StructureRef target, net.minecraft.nbt.CompoundTag evidence, boolean releasePlot) {
        SableStructureAccess.requireThread(server);
        var container = container(target.dimension());
        if (container == null) return SableRetirementStatus.HOST_UNAVAILABLE;
        if (SableContainerGuard.inContainerTick()) return SableRetirementStatus.CONTAINER_BUSY;
        try {
            var ship = container.getSubLevel(target.id());

            if (!TagValues.getBoolean(evidence, "saved").orElseThrow()) return SableRetirementStatus.MISSING_SAVED_POINTER;
            var position = new ChunkPos(TagValues.getInt(evidence, "chunk_x").orElseThrow(), TagValues.getInt(evidence, "chunk_z").orElseThrow());
            var storage = container.getHoldingChunkMap().getStorage();
            int storageIndex = TagValues.getInt(evidence, "storage").orElseThrow(), slot = TagValues.getInt(evidence, "slot").orElseThrow();
            var pointer = org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.holding.GlobalSavedSubLevelPointer.create(
                    position, (short) storageIndex, (short) slot);
            var file = storage.getRegionStorageFile(position, storageIndex);
            var image = file.read(slot);
            boolean ownedImage = image != null && org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.serialization.SubLevelData.fromTag(image)
                    .uuid().equals(target.id());
            boolean foreignImage = image != null && !ownedImage;
            if (!releasePlot && image == null && ship == null) {

                var holding = container.getHoldingChunkMap();
                if (holding.allHoldingSubLevels().containsKey(target.id())) return SableRetirementStatus.HOLDING_SOURCE_PRESENT;
                var cached = holding.loadedHoldingChunks().get(position.toLong());
                if (cached != null) {
                    if (cached.getSubLevelPointers().contains(pointer.local())) return SableRetirementStatus.EMPTY_SLOT_CACHED_INDEX;
                    for (var value : cached.getLoadedHoldingSubLevels()) {
                        if (value.data().uuid().equals(target.id())) return SableRetirementStatus.HOLDING_SOURCE_PRESENT;
                    }
                }
                var region = storage.getRegionFile(position);
                var tag = region.read(region.getIndex(position.getRegionLocalX(), position.getRegionLocalZ()));
                if (tag != null && org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.holding.SubLevelHoldingChunk
                        .from(position, tag).getSubLevelPointers().contains(pointer.local())) return SableRetirementStatus.EMPTY_SLOT_DURABLE_INDEX;
                file.flush(); region.flush();
                SableRestorationDurability.occupancy(container.getLevel());
                return SableRetirementStatus.RETIRED;
            }
            if (!releasePlot && foreignImage && ship == null) {

                var holding = container.getHoldingChunkMap();
                if (holding.allHoldingSubLevels().containsKey(target.id())) return SableRetirementStatus.HOLDING_SOURCE_PRESENT;
                var cached = holding.loadedHoldingChunks().get(position.toLong());
                if (cached != null) for (var value : cached.getLoadedHoldingSubLevels()) {
                    if (value.data().uuid().equals(target.id())) return SableRetirementStatus.HOLDING_SOURCE_PRESENT;
                }
                file.flush();
                storage.getRegionFile(position).flush();
                SableRestorationDurability.occupancy(container.getLevel());
                return SableRetirementStatus.RETIRED;
            }

            if (ship != null && (!(ship instanceof ServerSubLevel live) || !ownedImage
                    || !pointer.equals(live.getLastSerializationPointer()))) return SableRetirementStatus.LIVE_POINTER_CONFLICT;
            if (!retireHoldingSource(container, target.id(), pointer, ownedImage, foreignImage)) return SableRetirementStatus.HOLDING_POINTER_CONFLICT;
            if (ship != null) container.removeSubLevel(ship, SubLevelRemovalReason.REMOVED);
            if (container.getSubLevel(target.id()) != null) return SableRetirementStatus.SOURCE_STILL_LIVE;

            if (foreignImage) return SableRetirementStatus.FOREIGN_SLOT;

            if (ownedImage) container.getHoldingChunkMap()
                    .queuedDeletion().remove(pointer);
            var region = storage.getRegionFile(position);
            int index = region.getIndex(position.getRegionLocalX(), position.getRegionLocalZ());
            var holdingTag = region.read(index);
            if (holdingTag != null) {
                var holding = org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.holding.SubLevelHoldingChunk.from(position, holdingTag);
                var local = org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.holding.SavedSubLevelPointer.create((short) storageIndex, (short) slot);
                holding.getSubLevelPointers().remove(local);
                var updated = new net.minecraft.nbt.CompoundTag();
                holding.writeTo(updated);
                region.write(index, updated);
                region.flush();
            }

            file.write(slot, (net.minecraft.nbt.CompoundTag) null);
            file.flush();
            if (releasePlot) return releaseRestoredPlot(container, target, evidence, ownedImage)
                    ? SableRetirementStatus.RETIRED : SableRetirementStatus.PLOT_OWNERSHIP_CONFLICT;
            SableRestorationDurability.occupancy(container.getLevel());
            return SableRetirementStatus.RETIRED;
        } catch (java.io.IOException | RuntimeException failure) {
            AcademyCraft.LOGGER.error("Sable marked restoration retirement remains pending for {}", target.id(), failure);
            return SableRetirementStatus.STORAGE_FAILURE;
        }
    }

    private static boolean retireHoldingSource(ServerSubLevelContainer container, UUID source,
            org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.holding.GlobalSavedSubLevelPointer pointer,
            boolean ownedImage, boolean foreignImage) {
        var holding = container.getHoldingChunkMap();
        var indexed = holding.allHoldingSubLevels().get(source);
        if (indexed != null && !pointer.equals(indexed.pointer())) return false;
        var chunk = holding.loadedHoldingChunks().get(pointer.chunkPos().toLong());
        if (chunk == null) return indexed == null;
        boolean cachedSource = false;
        boolean foreignCachedPointer = false;
        for (var cached : chunk.getLoadedHoldingSubLevels()) {
            if (cached.data().uuid().equals(source)) {
                if (!pointer.equals(cached.pointer())) return false;
                cachedSource = true;
            } else if (pointer.equals(cached.pointer())) foreignCachedPointer = true;
        }
        if (indexed != null && !cachedSource || !foreignImage && foreignCachedPointer) return false;
        boolean ownsPointer = ownedImage || cachedSource;
        if (!foreignImage && !ownsPointer && chunk.getSubLevelPointers().contains(pointer.local())) return false;
        holding.allHoldingSubLevels().remove(source);
        chunk.removeHoldingSubLevel(source);
        if (!foreignImage && ownsPointer) chunk.getSubLevelPointers().remove(pointer.local());
        return true;
    }

    private static boolean releaseRestoredPlot(ServerSubLevelContainer container, StructureRef target,
                                               net.minecraft.nbt.CompoundTag evidence, boolean ownedImage) throws java.io.IOException {
        int x = TagValues.getInt(evidence, "plot_x").orElseThrow(), z = TagValues.getInt(evidence, "plot_z").orElseThrow();
        var replacement = container.getSubLevel(x, z);
        if (replacement != null) return false;
        var holding = container.getHoldingChunkMap();
        for (var cached : holding.allHoldingSubLevels().values()) {
            var plot = TagValues.getCompound(cached.data().fullTag(), "plot").orElse(null);
            if (plot == null || TagValues.getInt(plot, "plot_x").isEmpty() || TagValues.getInt(plot, "plot_z").isEmpty()) return false;
            if (TagValues.getInt(plot, "plot_x").orElseThrow() == x && TagValues.getInt(plot, "plot_z").orElseThrow() == z) return false;
        }
        int index = container.getIndex(x, z);

        if (!ownedImage && container.getOccupancy().get(index)) return false;
        container.getOccupancy().clear(index);
        SableRestorationDurability.occupancy(container.getLevel());
        return true;
    }

    @Override
    public boolean checkpointRestoration(StructureRef target) {
        var ship = ship(target);
        var container = container(target.dimension());
        if (ship == null || container == null || SableContainerGuard.inContainerTick()) return false;

        var pointer = ship.getLastSerializationPointer();
        if (pointer == null && org.academy.internal.common.structure.upgrade.lifecycle.LiveStructureProvenance
                .metadata(server, target).filter(metadata -> metadata.source()
                        == org.academy.api.common.structure.upgrade.StructureProvenance.CreationKind.SKILL_FRAGMENT).isPresent()) {
            if (!save(target)) return false;
            ship = ship(target);
            if (ship == null) return false;
            pointer = ship.getLastSerializationPointer();
        }
        if (pointer == null) return false;
        try {
            var storage = container.getHoldingChunkMap().getStorage();
            var file = storage.getRegionStorageFile(pointer.chunkPos(), pointer.storageIndex());
            var existing = file.read(pointer.subLevelIndex());
            if (existing != null && !org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.serialization.SubLevelData.fromTag(existing).uuid().equals(target.id())) return false;
            var data = org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.serialization.SubLevelSerializer.toData(ship, List.of());
            file.write(pointer.subLevelIndex(), data.fullTag());
            file.flush();
            var region = storage.getRegionFile(pointer.chunkPos());
            int index = region.getIndex(pointer.chunkPos().getRegionLocalX(), pointer.chunkPos().getRegionLocalZ());
            var tag = region.read(index);
            var holding = tag == null
                    ? org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.holding.SubLevelHoldingChunk.create(pointer.chunkPos())
                    : org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.holding.SubLevelHoldingChunk.from(pointer.chunkPos(), tag);
            if (!holding.getSubLevelPointers().contains(pointer.local())) holding.getSubLevelPointers().add(pointer.local());
            var updated = new net.minecraft.nbt.CompoundTag();
            holding.writeTo(updated);
            region.write(index, updated);
            region.flush();
            SableRestorationDurability.occupancy(ship.getLevel());
            return true;
        } catch (java.io.IOException | RuntimeException failure) {
            AcademyCraft.LOGGER.error("Sable restoration source checkpoint failed for {}", target.id(), failure);
            return false;
        }
    }

    @Override
    public boolean ready(StructureRef target) {
        return ship(target) != null;
    }

    @Override
    public boolean isolateRestoration(StructureRef target) {
        var source = ship(target);
        return source != null && SableRestorationIsolation.isolate(source.getLevel(), source);
    }

    @Override
    public StructureWriteResult writeCell(StructureRef target, BlockPos localOffset, BlockState state) {
        Objects.requireNonNull(localOffset, "localOffset");
        Objects.requireNonNull(state, "state");
        SableStructureAccess.requireThread(server);
        var ship = ship(target);
        if (ship == null) return StructureWriteResult.NOT_READY;
        var plot = ship.getPlot();
        var position = plotPosition(plot, ship.getLevel(), localOffset);
        if (position == null) return StructureWriteResult.OUT_OF_BOUNDS;
        var chunk = chunk(plot, position);
        if (chunk == null) return StructureWriteResult.NOT_READY;
        var current = chunk.getBlockState(position);
        if (!current.isAir()) return StructureWriteResult.CONFLICT;

        ScopedBinding.where(BlockUpdateFlags.CURRENT, WRITE_FLAGS).run(() -> chunk.setBlockState(position, state, false));
        return chunk.getBlockState(position).equals(state) ? StructureWriteResult.APPLIED
                : StructureWriteResult.REJECTED;
    }

    @Override
    public Optional<BlockState> readCell(StructureRef target, BlockPos localOffset) {
        Objects.requireNonNull(localOffset, "localOffset");
        SableStructureAccess.requireThread(server);
        var ship = ship(target);
        if (ship == null) return Optional.empty();
        var plot = ship.getPlot();
        var position = plotPosition(plot, ship.getLevel(), localOffset);
        if (position == null) return Optional.empty();
        var chunk = chunk(plot, position);
        return chunk == null ? Optional.empty() : Optional.of(chunk.getBlockState(position));
    }

    @Override
    public StructureWriteResult clearCell(StructureRef target, BlockPos localOffset, BlockState expected) {
        Objects.requireNonNull(expected, "expected");
        var current = readCell(target, localOffset).orElse(null);
        if (current == null) return StructureWriteResult.NOT_READY;
        if (current.isAir()) return StructureWriteResult.APPLIED;
        if (!current.equals(expected)) return StructureWriteResult.CONFLICT;
        return writeAir(target, localOffset);
    }

    @Override
    public void lockPayload(StructureRef target, List<BlockPos> positions, UUID operation) {
        var ship = ship(target);
        if (ship != null) PayloadIsolation.lock(ship.getLevel(), positions.stream()
                .map(pos -> ship.getPlot().getCenterBlock().offset(pos)).toList(), operation);
    }

    @Override
    public Optional<StructureBlockData> readData(StructureRef target, BlockPos local) {
        var ship = ship(target);
        if (ship == null) return Optional.empty();
        var position = plotPosition(ship.getPlot(), ship.getLevel(), local);
        return position == null || chunk(ship.getPlot(), position) == null ? Optional.empty()
                : Optional.of(StructureCellPayload.read(ship.getLevel(), position));
    }

    @Override
    public StructureWriteResult writeData(StructureRef target, BlockPos local, StructureBlockData data) {
        var ship = ship(target);
        if (ship == null) return StructureWriteResult.NOT_READY;
        var position = plotPosition(ship.getPlot(), ship.getLevel(), local);
        if (position == null) return StructureWriteResult.OUT_OF_BOUNDS;
        var chunk = chunk(ship.getPlot(), position);
        if (chunk == null) return StructureWriteResult.NOT_READY;
        var current = chunk.getBlockState(position);

        if (!current.isAir()) {
            if (!current.equals(data.state()) || data.blockEntityData() == null) return StructureWriteResult.CONFLICT;
            var empty = ((net.minecraft.world.level.block.EntityBlock) current.getBlock()).newBlockEntity(position, current);
            if (empty == null || !StructureCellPayload.read(ship.getLevel(), position).equals(StructureCellPayload.normalize(
                    new StructureBlockData(current, empty.saveWithFullMetadata(ship.getLevel().registryAccess()))))) return StructureWriteResult.CONFLICT;
        }
        StructureCellPayload.write(ship.getLevel(), position, data, WRITE_FLAGS);
        return StructureWriteResult.APPLIED;
    }

    @Override
    public StructureWriteResult clearData(StructureRef target, BlockPos local, StructureBlockData expected) {
        var ship = ship(target);
        if (ship == null) return StructureWriteResult.NOT_READY;
        var position = plotPosition(ship.getPlot(), ship.getLevel(), local);
        if (position == null) return StructureWriteResult.OUT_OF_BOUNDS;
        if (chunk(ship.getPlot(), position) == null) return StructureWriteResult.NOT_READY;
        var current = StructureCellPayload.read(ship.getLevel(), position);
        if (current.state().isAir()) return StructureWriteResult.APPLIED;
        if (!current.equals(StructureCellPayload.normalize(expected))) return StructureWriteResult.CONFLICT;
        StructureCellPayload.write(ship.getLevel(), position, new StructureBlockData(Blocks.AIR.defaultBlockState()), WRITE_FLAGS);
        return StructureWriteResult.APPLIED;
    }

    @Override
    public boolean quarantined(StructureRef target) {
        var ship = ship(target);
        return ship == null || emptyBounds(ship.getPlot());
    }

    @Override
    public void deactivate(StructureRef target) {

    }

    @Override
    public boolean save(StructureRef target) {
        SableStructureAccess.requireThread(server);
        var container = container(target.dimension());
        if (container == null) return false;
        try {
            container.getHoldingChunkMap().saveAll();
            return true;
        } catch (RuntimeException | LinkageError failure) {
            if (!removeInvalidBodies(container, target.id())) {
                AcademyCraft.LOGGER.error("Sable capture checkpoint failed for {}", target.id(), failure);
                return false;
            }
            AcademyCraft.LOGGER.warn("Sable capture checkpoint pruned invalid sub-levels and retries for {}",
                    target.id());
            try {
                container.getHoldingChunkMap().saveAll();
                return true;
            } catch (RuntimeException | LinkageError retry) {
                retry.addSuppressed(failure);
                AcademyCraft.LOGGER.error("Sable capture checkpoint failed for {}", target.id(), retry);
                return false;
            }
        }
    }

    @Override
    public boolean releaseEmpty(StructureRef target) {
        SableStructureAccess.requireThread(server);
        var container = container(target.dimension());
        if (container == null) return false;
        var subLevel = container.getSubLevel(target.id());
        if (subLevel == null) return false;
        if (subLevel instanceof ServerSubLevel saved && saved.getLastSerializationPointer() != null) {
            var evidence = restorationEvidence(target).orElseThrow(() -> new IllegalStateException("Missing Sable rollback ownership evidence"));

            if (!retireRestored(target, evidence)) throw new IllegalStateException("Sable rollback retirement is not durable");
            return true;
        }
        try {
            var executed = SableContainerGuard.containerMutation("sable.capture.release",
                    () -> container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED));
            return executed ? container.getSubLevel(target.id()) == null : true;
        } catch (RuntimeException | LinkageError failure) {
            AcademyCraft.LOGGER.error("Sable capture could not remove target {}", target.id(), failure);
            return false;
        }
    }

    @Override
    public boolean save(StructureRef target, List<BlockPos> sourcePositions) {
        var ship = ship(target);
        if (ship == null || !save(target) || !checkpointRestoration(target)) return false;

        return org.academy.internal.common.sublevel.TargetedChunkDurability.saveAround(ship.getLevel(), sourcePositions);
    }

    @Override
    public Optional<StructureHandle> resolve(StructureRef target, boolean recovery) {
        SableStructureAccess.requireThread(server);

        return SableStructureAccess.resolveHandle(server, target).map(handle -> handle);
    }

    @Override
    public boolean verifyCopy(StructureRef target, int expectedCells) {
        var ship = ship(target);
        return ship != null && !emptyBounds(ship.getPlot());
    }

    @Override
    public boolean finalizeTarget(StructureRef target, BlockPos origin, List<BlockPos> sourcePositions) {
        Objects.requireNonNull(origin, "origin");
        SableStructureAccess.requireThread(server);
        var ship = ship(target);
        return ship != null && alignCaptureGrid(ship, origin);
    }

    private static boolean alignCaptureGrid(ServerSubLevel ship, BlockPos origin) {
        ship.updateMergedMassData(1.0f);
        var mass = ship.getMassTracker();
        if (mass == null || !Double.isFinite(mass.getMass()) || mass.getMass() <= 0
                || mass.getCenterOfMass() == null) return false;
        var center = mass.getCenterOfMass();
        if (!Double.isFinite(center.x()) || !Double.isFinite(center.y()) || !Double.isFinite(center.z())) {
            return false;
        }
        var container = SubLevelContainer.getContainer(ship.getLevel());
        if (container == null) return false;
        var plotOrigin = ship.getPlot().getCenterBlock();
        var position = new Vector3d(
                origin.getX() + (center.x() - plotOrigin.getX()),
                origin.getY() + (center.y() - plotOrigin.getY()),
                origin.getZ() + (center.z() - plotOrigin.getZ()));
        var pose = ship.logicalPose();
        pose.rotationPoint().set(center);
        container.physicsSystem().getPipeline().teleport(ship, position, new Quaterniond());
        ship.updateLastPose();
        ship.updateBoundingBox();
        return true;
    }

    private StructureWriteResult writeAir(StructureRef target, BlockPos localOffset) {
        var ship = ship(target);
        if (ship == null) return StructureWriteResult.NOT_READY;
        var plot = ship.getPlot();
        var position = plotPosition(plot, ship.getLevel(), localOffset);
        if (position == null) return StructureWriteResult.OUT_OF_BOUNDS;
        var chunk = chunk(plot, position);
        if (chunk == null) return StructureWriteResult.NOT_READY;
        ScopedBinding.where(BlockUpdateFlags.CURRENT, WRITE_FLAGS).run(() -> chunk.setBlockState(position, Blocks.AIR.defaultBlockState(), false));
        return chunk.getBlockState(position).isAir() ? StructureWriteResult.APPLIED
                : StructureWriteResult.REJECTED;
    }

    private static void prepareChunks(LevelPlot plot, BlockPos plotOrigin) {
        var start = new ChunkPos(plotOrigin.getX() >> 4, plotOrigin.getZ() >> 4);
        var end = plotOrigin.offset(PREFABRICATED_SPAN, 0, PREFABRICATED_SPAN);
        var last = new ChunkPos(end.getX() >> 4, end.getZ() >> 4);
        for (int x = start.x; x <= last.x; x++) {
            for (int z = start.z; z <= last.z; z++) {
                var global = new ChunkPos(x, z);
                if (plot.getChunkHolder(plot.toLocal(global)) == null) plot.newEmptyChunk(global);
            }
        }
    }

    private static @Nullable BlockPos plotPosition(LevelPlot plot, ServerLevel host, BlockPos localOffset) {
        final BlockPos position;
        try {
            position = SableStructureTransforms.plotPosition(plot.getCenterBlock(), localOffset);
        } catch (ArithmeticException overflow) {
            return null;
        }
        if (host.isOutsideBuildHeight(position) || !plot.contains(position.getX(), position.getZ())) return null;
        return position;
    }

    private static @Nullable LevelChunk chunk(LevelPlot plot, BlockPos position) {
        var global = new ChunkPos(position.getX() >> 4, position.getZ() >> 4);
        var holder = plot.getChunkHolder(plot.toLocal(global));
        return holder == null ? null : holder.getChunk();
    }

    private static boolean emptyBounds(LevelPlot plot) {
        var bounds = plot.getBoundingBox();
        return bounds == null || bounds == BoundingBox3i.EMPTY || bounds.volume() <= 0;
    }

    private void removeQuietly(ServerSubLevelContainer container, ServerSubLevel ship) {
        SableContainerGuard.containerMutation("sable.capture.rollback", () -> {
            try {
                container.removeSubLevel(ship, SubLevelRemovalReason.REMOVED);
            } catch (RuntimeException | LinkageError failure) {
                AcademyCraft.LOGGER.error("Sable capture could not remove a failed allocation", failure);
            }
        });
    }

    private static boolean removeInvalidBodies(ServerSubLevelContainer container, UUID targetId) {
        var bodies = new ArrayList<CaptureCheckpointPolicy.Body>();
        var ships = new HashMap<UUID, ServerSubLevel>();
        for (var subLevel : List.copyOf(container.getAllSubLevels())) {
            if (subLevel.getUniqueId().equals(targetId)) continue;
            var tracker = subLevel.getMassTracker();
            bodies.add(new CaptureCheckpointPolicy.Body(subLevel.getUniqueId(), subLevel.isRemoved(),
                    tracker != null && !tracker.isInvalid()));
            ships.put(subLevel.getUniqueId(), subLevel);
        }
        var removed = false;
        for (var id : CaptureCheckpointPolicy.invalidBodies(targetId, bodies)) {
            var ship = ships.get(id);
            if (ship == null) continue;
            try {
                if (!ship.isRemoved()) {
                    ship.getPlot().destroyAllBlocks();
                    ship.markRemoved();
                }
                container.removeSubLevel(ship, SubLevelRemovalReason.REMOVED);
                removed = true;
            } catch (RuntimeException | LinkageError failure) {
                AcademyCraft.LOGGER.error("Sable capture could not prune an invalid sub-level {}", id, failure);
            }
        }
        return removed;
    }

    private @Nullable ServerSubLevel ship(StructureRef target) {
        if (!StructureBackendRouter.SABLE_ID.equals(target.backend()) || target.generation() != 0) return null;
        var container = container(target.dimension());
        if (container == null) return null;
        var subLevel = container.getSubLevel(target.id());
        return subLevel instanceof ServerSubLevel ship && !ship.isRemoved() ? ship : null;
    }

    private @Nullable ServerSubLevelContainer container(ResourceLocation dimension) {
        for (var level : server.getAllLevels()) {
            if (!level.dimension().location().equals(dimension)) continue;
            return SubLevelContainer.getContainer(level);
        }
        return null;
    }
}
