package org.academy.api.common.ability.program;

import net.minecraft.resources.Identifier;

import java.util.Set;

public record ProgramNodeScope(
        Set<Identifier> allowedCategories,
        Set<Identifier> requiredCapabilities
) {
    public static final ProgramNodeScope COMMON = new ProgramNodeScope(Set.of(), Set.of());

    public ProgramNodeScope {
        allowedCategories = Set.copyOf(allowedCategories);
        requiredCapabilities = Set.copyOf(requiredCapabilities);
    }

    public static ProgramNodeScope category(Identifier category) {
        return new ProgramNodeScope(Set.of(category), Set.of());
    }

    public boolean allowsCategory(Identifier category) {
        return allowedCategories.isEmpty() || allowedCategories.contains(category);
    }
}
