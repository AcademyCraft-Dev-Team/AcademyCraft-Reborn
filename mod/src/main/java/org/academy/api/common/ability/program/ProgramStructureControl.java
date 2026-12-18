package org.academy.api.common.ability.program;

import org.academy.api.common.structure.StructureRef;

import java.util.Objects;
import java.util.UUID;

public record ProgramStructureControl(
        StructureRef reference,
        UUID structureRuntimeId,
        UUID controlId,
        UUID actorId,
        UUID runtimeToken
) {
    public ProgramStructureControl {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(structureRuntimeId, "structureRuntimeId");
        Objects.requireNonNull(controlId, "controlId");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(runtimeToken, "runtimeToken");
    }
}
