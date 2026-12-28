package org.academy.internal.common.ability.program.registry;

import net.minecraft.core.Holder;
import org.academy.api.common.ability.program.registry.ProgramNodeLookup;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.api.common.registries.Registries;
import org.jspecify.annotations.Nullable;

public final class RegistryProgramNodeLookup implements ProgramNodeLookup {
    public static final RegistryProgramNodeLookup INSTANCE = new RegistryProgramNodeLookup();

    private RegistryProgramNodeLookup() {
    }

    @Override
    public @Nullable ProgramNodeType<?> find(ResourceLocation id) {
        return Registries.PROGRAM_NODE_TYPES.getHolder(id)
                .map(Holder.Reference::value)
                .orElse(null);
    }
}
