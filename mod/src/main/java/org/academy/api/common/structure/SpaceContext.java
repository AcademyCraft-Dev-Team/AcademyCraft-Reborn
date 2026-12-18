package org.academy.api.common.structure;

import java.util.Objects;
import java.util.UUID;

public record SpaceContext(StructureRef reference, UUID runtimeId, StructurePose pose,
                           StructureWorldAccess world) {
    public SpaceContext {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(runtimeId, "runtimeId");
        Objects.requireNonNull(pose, "pose");
        Objects.requireNonNull(world, "world");
    }
}
