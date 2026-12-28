package org.academy.internal.common.sublevel;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.*;
import org.academy.internal.common.structure.space.StructureBlockSummaries;
import org.academy.internal.common.structure.transaction.PayloadIsolation;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class SubLevelStructureHandle implements StructureHandle {
    private final SubLevel subLevel;
    private final PlotStorage storage;
    private final StructureRef reference;
    private final UUID runtimeId;
    private final boolean allowInactive;

    public SubLevelStructureHandle(SubLevel subLevel, PlotStorage storage, ResourceLocation dimension) {
        this(subLevel, storage, dimension, false);
    }

    SubLevelStructureHandle(SubLevel subLevel, PlotStorage storage, ResourceLocation dimension, boolean allowInactive) {
        this.allowInactive = allowInactive;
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
    public StructureRef reference() {
        return reference;
    }

    @Override
    public StructureLifecycle lifecycle() {
        return lifecycle(subLevel, reference, runtimeId, allowInactive);
    }

    private static StructureLifecycle lifecycle(SubLevel subLevel, StructureRef reference, UUID runtimeId,
                                                boolean allowInactive) {
        if (!SubLevelActivationRegistry.matches(subLevel.id(), runtimeId, reference.generation())) {
            return StructureLifecycle.UNLOADED;
        }
        return switch (subLevel.state()) {
            case LOADING, ALLOCATED -> StructureLifecycle.LOADING;
            case ACTIVE, SLEEPING -> StructureLifecycle.ACTIVE;
            case INACTIVE -> allowInactive ? StructureLifecycle.ACTIVE : StructureLifecycle.UNLOADED;
            case REMOVED -> StructureLifecycle.UNLOADED;
        };
    }

    @Override
    public UUID runtimeId() {
        return runtimeId;
    }

    @Override
    public long geometryRevision() {
        return subLevel.geometryRevision();
    }

    @Override
    public StructurePose pose() {
        requireActive();
        return subLevel.pose();
    }

    @Override
    public void setPose(StructurePose pose) {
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
    public StructureWorldAccess world() {
        return new Access(reference, runtimeId, subLevel, storage, allowInactive);
    }

    private void requireActive() {
        if (lifecycle() != StructureLifecycle.ACTIVE) {
            throw new IllegalStateException("SubLevel handle is not active: " + lifecycle());
        }
    }

    private record Access(StructureRef reference, UUID runtimeId, SubLevel subLevel, PlotStorage storage,
                          boolean allowInactive) implements StructureWorldAccess {
        private Access {
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(subLevel, "subLevel");
            Objects.requireNonNull(storage, "storage");
        }

        @Override
        public StructureBlockData read(BlockPos localPosition) {
            requireBounds(localPosition);
            requireReady();
            var state = storage.blockState(subLevel.plot(), localPosition);
            return new StructureBlockData(state, saveBlockEntity(localPosition));
        }

        @Override
        public Optional<StructureBlockSummary> summarize(int maximumCells) {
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
        public StructureWriteResult compareAndSet(BlockPos localPosition, StructureBlockData expected,
                                                  StructureBlockData replacement) {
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
            if (lifecycle(subLevel, reference, runtimeId, allowInactive) != StructureLifecycle.ACTIVE) {
                throw new IllegalStateException("SubLevel world access is not active");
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
