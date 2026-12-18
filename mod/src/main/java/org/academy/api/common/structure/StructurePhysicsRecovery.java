package org.academy.api.common.structure;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record StructurePhysicsRecovery(Status status, @Nullable StructurePhysicsRegion region, String diagnostic) {
    public StructurePhysicsRecovery {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(diagnostic, "diagnostic");
        if ((status == Status.RECOVERED) != (region != null)) {
            throw new IllegalArgumentException("Only a recovered result may contain a region");
        }
    }

    public enum Status {
        RECOVERED,

        WAITING,

        REJECTED
    }
}
