package org.academy.internal.common.structure.transaction;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.api.common.structure.StructureBlockData;
import org.academy.api.common.structure.StructureHandle;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureWriteResult;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CaptureTarget {

    default Optional<List<RestorationCell>> restorationCells(StructureRef reference) {
        return Optional.empty();
    }

    default Optional<CompoundTag> restorationEvidence(StructureRef reference) {
        return Optional.empty();
    }

    default boolean checkpointRestoration(StructureRef reference) {
        return false;
    }

    default boolean isolateRestoration(StructureRef reference) {
        return false;
    }

    default boolean retireRestored(StructureRef reference, CompoundTag evidence) {
        return false;
    }

    default void lockPayload(StructureRef target, List<BlockPos> localPositions, UUID operation) {
    }

    default StructureWriteResult writeData(StructureRef target, BlockPos local, StructureBlockData data) {
        return data.blockEntityData() == null ? writeCell(target, local, data.state()) : StructureWriteResult.REJECTED;
    }

    default Optional<StructureBlockData> readData(StructureRef target, BlockPos local) {
        return readCell(target, local).map(StructureBlockData::new);
    }

    default StructureWriteResult clearData(StructureRef target, BlockPos local, StructureBlockData expected) {
        if (readData(target, local).filter(StructureCellPayload.normalize(expected)::equals).isEmpty())
            return StructureWriteResult.CONFLICT;
        return clearCell(target, local, expected.state());
    }

    default boolean canSeed(ServerLevel host, BlockPos position, BlockState state) {
        return !state.isAir();
    }

    Optional<StructureRef> allocate(ServerLevel host, BlockPos origin, BlockPos seedOffset, BlockState seedState);

    default Optional<StructureRef> allocate(ServerLevel host, BlockPos origin, BlockPos seedOffset,
                                            BlockState seedState, List<BlockPos> positions, UUID transactionId) {
        return allocate(host, origin, seedOffset, seedState);
    }

    default String allocationFailureDetail() {
        return "capture_capacity_unavailable";
    }

    default @Nullable String rejectionDetail(ServerLevel host, BlockPos position, BlockState state,
                                             @Nullable BlockEntity blockEntity) {
        return NativeCaptureWhitelist.rejectionDetail(host, position, state, blockEntity);
    }

    default double estimateMass(ServerLevel host, List<BlockPos> positions) {
        return Double.NaN;
    }

    int cellBudget();

    boolean ready(StructureRef target);

    StructureWriteResult writeCell(StructureRef target, BlockPos localOffset, BlockState state);

    Optional<BlockState> readCell(StructureRef target, BlockPos localOffset);

    StructureWriteResult clearCell(StructureRef target, BlockPos localOffset, BlockState expected);

    boolean quarantined(StructureRef target);

    void deactivate(StructureRef target);

    boolean save(StructureRef target);

    default boolean save(StructureRef target, List<BlockPos> sourcePositions) {
        return save(target);
    }

    boolean releaseEmpty(StructureRef target);

    Optional<StructureHandle> resolve(StructureRef target, boolean recovery);

    boolean verifyCopy(StructureRef target, int expectedCells);

    default boolean finalizeTarget(StructureRef target, BlockPos origin, List<BlockPos> positions) {
        return true;
    }

    default boolean preparePhysics(ServerLevel host, StructureRef target, BlockPos origin, List<BlockPos> positions) {
        return true;
    }

    default void releasePhysics(ServerLevel host, StructureRef target) {
    }

    Identifier backendId();

    record RestorationCell(BlockPos localPosition, StructureBlockData data) {
        public RestorationCell {
            localPosition = localPosition.immutable();
            data = StructureCellPayload.normalize(data);
        }

        public RestorationCell(BlockPos position, BlockState state) {
            this(position, new StructureBlockData(state));
        }

        public BlockState state() {
            return data.state();
        }
    }
}
