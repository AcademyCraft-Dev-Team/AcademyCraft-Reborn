package org.academy.api.common.ability.program;

import net.minecraft.core.BlockPos;

import java.util.Objects;

public record ProgramStructureAnchor(
        ProgramStructureReference structure,
        BlockPos localPosition
) {
    public ProgramStructureAnchor {
        Objects.requireNonNull(structure, "structure");
        localPosition = Objects.requireNonNull(localPosition, "localPosition").immutable();
    }
}
