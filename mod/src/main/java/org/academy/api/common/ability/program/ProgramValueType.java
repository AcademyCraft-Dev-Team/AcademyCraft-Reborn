package org.academy.api.common.ability.program;

import net.minecraft.resources.Identifier;

import java.util.Objects;

public record ProgramValueType(Identifier id) {
    public ProgramValueType {
        Objects.requireNonNull(id, "id");
    }
}
