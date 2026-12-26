package org.academy.api.common.structure;

import net.minecraft.core.BlockPos;

import java.util.Optional;

public interface StructureWorldAccess {
    StructureRef reference();

    default Optional<StructureBlockSummary> summarize(int maximumCells) {
        StructureBlockSummary.requireBudget(maximumCells);
        return Optional.empty();
    }

    StructureBlockData read(BlockPos localPosition);

    StructureWriteResult compareAndSet(
            BlockPos localPosition,
            StructureBlockData expected,
            StructureBlockData replacement);
}
