package org.academy.api.common.ability.program;

import java.util.Objects;

public record ProgramValue<T>(ProgramValueType type, T value) {
    public ProgramValue {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
    }
}
