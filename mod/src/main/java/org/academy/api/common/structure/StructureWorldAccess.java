package org.academy.api.common.structure;

import net.minecraft.core.BlockPos;

public interface StructureWorldAccess {
    StructureRef reference();

    default java.util.Optional<StructureBlockSummary> summarize(int maximumCells) {
        StructureBlockSummary.requireBudget(maximumCells);
        return java.util.Optional.empty();
    }

    StructureBlockData read(BlockPos localPosition);

    StructureWriteResult compareAndSet(
            BlockPos localPosition,
            StructureBlockData expected,
            StructureBlockData replacement);
}
