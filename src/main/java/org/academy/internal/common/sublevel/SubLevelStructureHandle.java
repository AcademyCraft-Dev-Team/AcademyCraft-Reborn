package org.academy.internal.common.sublevel;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.academy.api.common.structure.StructureBlockData;
import org.academy.api.common.structure.StructureBlockSummary;
import org.academy.api.common.structure.StructureHandle;
import org.academy.api.common.structure.StructureLifecycle;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureWriteResult;
import org.academy.api.common.structure.StructureWorldAccess;
import org.academy.AcademyCraft;
import org.academy.internal.common.structure.space.StructureBlockSummaries;
import org.academy.internal.common.structure.transaction.PayloadIsolation;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** StructureHandle adapter for one plot-backed SubLevel activation. */
public final class SubLevelStructureHandle implements StructureHandle {
    private final SubLevel subLevel;
    private final PlotStorage storage;
    private final StructureRef reference;
    private final UUID runtimeId;

    public SubLevelStructureHandle(SubLevel subLevel, PlotStorage storage, Identifier dimension) {
        this.subLevel = Objects.requireNonNull(subLevel, "subLevel");
        this.storage = Objects.requireNonNull(storage, "storage");
        var activation = SubLevelActivationRegistry.activation(subLevel.id());
        this.reference = SubLevelStructureRefs.of(subLevel, Objects.requireNonNull(dimension, "dimension"),
                activation.generation());
        this.runtimeId = activation.runtimeId();
    }

    public SubLevel subLevel() {
        return subLevel;
    }

    @Override
    public @NonNull StructureRef reference() {
        return reference;
    }

    @Override
    public @NonNull StructureLifecycle lifecycle() {
        if (!SubLevelActivationRegistry.matches(subLevel.id(), runtimeId, reference.generation())) {
            return StructureLifecycle.UNLOADED;
        }
        return switch (subLevel.state()) {
            case LOADING, ALLOCATED -> StructureLifecycle.LOADING;
            case ACTIVE, SLEEPING -> StructureLifecycle.ACTIVE;
            case INACTIVE, REMOVED -> StructureLifecycle.UNLOADED;
        };
    }

    @Override
    public @NonNull UUID runtimeId() {
        return runtimeId;
    }

    @Override
    public long geometryRevision() {
        return subLevel.geometryRevision();
    }

    @Override
    public @NonNull StructurePose pose() {
        requireActive();
        return subLevel.pose();
    }

    @Override
    public void setPose(@NonNull StructurePose pose) {
        Objects.requireNonNull(pose, "pose");
        if (!SubLevelActivationRegistry.matches(subLevel.id(), runtimeId, reference.generation())) {
            throw new IllegalStateException("SubLevel handle belongs to an expired activation");
        }
        if (lifecycle() == StructureLifecycle.ACTIVE) {
            throw new IllegalStateException("Active SubLevel is owned by the physics solver");
        }
        if (lifecycle() != StructureLifecycle.UNLOADED) {
            throw new IllegalStateException("SubLevel is not editable in lifecycle " + lifecycle());
        }
        subLevel.setPose(pose);
    }

    @Override
    public @NonNull StructureWorldAccess world() {
        return new Access(reference, runtimeId, subLevel, storage);
    }

    private void requireActive() {
        if (lifecycle() != StructureLifecycle.ACTIVE) {
            throw new IllegalStateException("SubLevel handle is not active: " + lifecycle());
        }
    }

    private record Access(StructureRef reference, UUID runtimeId, SubLevel subLevel, PlotStorage storage)
            implements StructureWorldAccess {
        private Access {
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(subLevel, "subLevel");
            Objects.requireNonNull(storage, "storage");
        }

        @Override
        public @NonNull StructureBlockData read(@NonNull BlockPos localPosition) {
            requireBounds(localPosition);
            requireReady();
            var state = storage.blockState(subLevel.plot(), localPosition);
            return new StructureBlockData(state, saveBlockEntity(localPosition));
        }

        @Override
        public @NonNull Optional<StructureBlockSummary> summarize(int maximumCells) {
            requireReady();
            var bounds = subLevel.localBounds();
            return StructureBlockSummaries.scan(
                    BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                    BlockPos.containing(Math.ceil(bounds.maxX) - 1, Math.ceil(bounds.maxY) - 1, Math.ceil(bounds.maxZ) - 1),
                    maximumCells, local -> {
                        if (!storage.resident(subLevel.plot(), local)) return Optional.empty();
                        var world = storage.worldPosition(subLevel.plot(), local);
                        var chunk = storage.level().getChunkSource().getChunkNow(world.getX() >> 4, world.getZ() >> 4);
                        return chunk == null ? Optional.empty() : Optional.of(chunk.getBlockState(world));
                    });
        }

        @Override
        public @NonNull StructureWriteResult compareAndSet(@NonNull BlockPos localPosition, @NonNull StructureBlockData expected,
                                                  @NonNull StructureBlockData replacement) {
            var current = read(localPosition);
            var storageLevel = storage.level();
            if (storage.resident(subLevel.plot(), localPosition)
                    && PayloadIsolation.denied(storageLevel, storage.worldPosition(subLevel.plot(), localPosition))) return StructureWriteResult.NOT_READY;
            if (!same(current, expected)) return StructureWriteResult.CONFLICT;
            if (same(current, replacement)) return StructureWriteResult.APPLIED;
            var runtime = SubLevelServer.runtime(storageLevel.getServer(), subLevel.id()).orElse(null);
            if (runtime == null || runtime.get(subLevel.id()).filter(value -> value == subLevel).isEmpty()
                    || !runtime.prepareEdit(subLevel.id(), localPosition, 0, replacement.state().isAir() ? 0 : 1)) return StructureWriteResult.REJECTED;
            if (current.state() != replacement.state()
                    && !storage.setBlock(subLevel.plot(), localPosition, replacement.state(),
                    SubLevelCaptureService.TRANSACTION_FLAGS)) {
                return StructureWriteResult.REJECTED;
            }
            try {
                var blockEntityData = replacement.blockEntityData();
                if (blockEntityData != null) {
                    var world = storage.worldPosition(subLevel.plot(), localPosition);
                    var loaded = BlockEntity.loadStatic(world, replacement.state(),
                            blockEntityData, storageLevel.registryAccess());
                    if (loaded == null) {
                        restoreExpected(localPosition, expected);
                        return StructureWriteResult.REJECTED;
                    }
                    storageLevel.setBlockEntity(loaded);
                    loaded.setChanged();
                }
            } catch (RuntimeException failure) {
                restoreExpected(localPosition, expected);
                return StructureWriteResult.REJECTED;
            }
            runtime.refreshGeometry(subLevel.id());
            return StructureWriteResult.APPLIED;
        }

        private void requireReady() {
            if (subLevel.state() != SubLevelState.ACTIVE && subLevel.state() != SubLevelState.SLEEPING) {
                throw new IllegalStateException("SubLevel world access is not active");
            }
            if (!SubLevelActivationRegistry.matches(subLevel.id(), runtimeId, reference.generation())) {
                throw new IllegalStateException("SubLevel world access belongs to an expired activation");
            }
            if (!storage.level().getServer().isSameThread()) {
                throw new IllegalStateException("SubLevel world access is server-thread confined");
            }
        }

        private void requireBounds(BlockPos local) {
            Objects.requireNonNull(local, "local");
            if (local.getX() < -PlotLayout.SPACIOUS_RADIUS || local.getX() >= PlotLayout.SPACIOUS_RADIUS
                    || local.getZ() < -PlotLayout.SPACIOUS_RADIUS || local.getZ() >= PlotLayout.SPACIOUS_RADIUS
                    || storage.level().isOutsideBuildHeight(local)) {
                throw new IllegalArgumentException("Local position exceeds SubLevel storage limits: " + local);
            }
        }

        private @Nullable CompoundTag saveBlockEntity(BlockPos local) {
            var entity = storage.blockEntity(subLevel.plot(), local);
            return entity == null ? null : entity.saveWithFullMetadata(storage.level().registryAccess());
        }

        private void restoreExpected(BlockPos localPosition, StructureBlockData expected) {
            storage.setBlock(subLevel.plot(), localPosition, expected.state(), SubLevelCaptureService.TRANSACTION_FLAGS);
            var world = storage.worldPosition(subLevel.plot(), localPosition);
            var blockEntityData = expected.blockEntityData();
            var storageLevel = storage.level();
            if (blockEntityData == null) {
                if (storage.blockEntity(subLevel.plot(), localPosition) != null) {
                    storageLevel.getChunkAt(world).removeBlockEntity(world);
                }
                return;
            }
            try {
                var loaded = BlockEntity.loadStatic(world, expected.state(), blockEntityData,
                        storageLevel.registryAccess());
                if (loaded != null) {
                    storageLevel.setBlockEntity(loaded);
                    loaded.setChanged();
                }
            } catch (RuntimeException failure) {
                AcademyCraft.LOGGER.error("SubLevel CAS rollback could not restore BlockEntity at {}", localPosition, failure);
            }
        }

        private static boolean same(StructureBlockData left, StructureBlockData right) {
            if (left.state() != right.state()) return false;
            var leftTag = left.blockEntityData();
            var rightTag = right.blockEntityData();
            return Objects.equals(leftTag, rightTag);
        }
    }
}
