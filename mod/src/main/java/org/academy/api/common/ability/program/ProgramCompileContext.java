package org.academy.api.common.ability.program;

import net.minecraft.resources.Identifier;

import java.util.Objects;
import java.util.Set;

public record ProgramCompileContext(
        Identifier category,
        Set<Identifier> capabilities,
        ProgramLimits limits
) {
    public ProgramCompileContext {
        Objects.requireNonNull(category, "category");
        capabilities = Set.copyOf(capabilities);
    }
}
