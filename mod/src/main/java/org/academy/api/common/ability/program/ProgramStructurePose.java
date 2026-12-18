package org.academy.api.common.ability.program;

import java.util.Objects;

public record ProgramStructurePose(ProgramDirection axis, double angleRadians) {
    public ProgramStructurePose {
        Objects.requireNonNull(axis, "axis");
        if (!Double.isFinite(angleRadians)) {
            throw new IllegalArgumentException("Structure pose angle is not finite");
        }
    }
}
