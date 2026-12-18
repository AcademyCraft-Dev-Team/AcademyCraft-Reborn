package org.academy.api.common.structure;

import java.util.Objects;

public record StructureBackendStatus(Mode mode, int storedNativeStructures, String diagnostic) {
    public StructureBackendStatus {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(diagnostic, "diagnostic");
        if (storedNativeStructures < 0) throw new IllegalArgumentException("Negative structure count");
    }

    public enum Mode {

        NATIVE,

        MIGRATION_REQUIRED,

        INCOMPATIBLE
    }
}
