package org.academy.api.common.ability.program;

import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

public record ProgramValueType(ResourceLocation id) {
    public ProgramValueType {
        Objects.requireNonNull(id, "id");
    }
}
