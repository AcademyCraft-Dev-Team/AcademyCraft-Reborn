package org.academy.api.common.ability.program;

import org.academy.api.common.structure.StructureHandle;
import org.academy.api.common.structure.StructureRef;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

public record ProgramStructureReference(StructureRef reference, UUID runtimeId) {
    public ProgramStructureReference {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(runtimeId, "runtimeId");
    }

    public boolean matches(@Nullable StructureHandle handle) {
        return handle != null && reference.equals(handle.reference()) && runtimeId.equals(handle.runtimeId());
    }
}
