package org.academy.api.common.ability.program;

import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.registries.Registries;
import java.util.Objects;

public record ProgramProfile(ResourceKey<ProgramNodeType<?>> entryNode, ProgramLimits limits,
                             ProgramSpatialLimits spatialLimits) {
    public ProgramProfile {
        Objects.requireNonNull(entryNode);
        Objects.requireNonNull(limits);
        Objects.requireNonNull(spatialLimits);
    }

    public static ProgramProfile standard(ResourceKey<ProgramNodeType<?>> entryNode) {
        return new ProgramProfile(entryNode, ProgramLimits.DEFAULT, ProgramSpatialLimits.DEFAULT);
    }

    public static ProgramProfile standard(ResourceLocation entryNode) {
        return standard(ResourceKey.<ProgramNodeType<?>>create(Registries.Keys.PROGRAM_NODE_TYPES, entryNode));
    }
}
