package org.academy.internal.common.ability.program.registry;

import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.internal.common.ability.program.registry.ProgramNodeLookup;
import org.academy.api.common.registries.Registries;
import org.jspecify.annotations.Nullable;

public final class RegistryProgramNodeLookup implements ProgramNodeLookup {
    public static final RegistryProgramNodeLookup INSTANCE = new RegistryProgramNodeLookup();

    private RegistryProgramNodeLookup() {
    }

    @Override
    public @Nullable ProgramNodeType<?> find(Identifier id) {
        return Registries.PROGRAM_NODE_TYPES.getValue(id);
    }
}
