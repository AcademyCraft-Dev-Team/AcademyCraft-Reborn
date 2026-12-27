package org.academy.api.common.structure;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.Optional;

public interface StructureBackend {
    ResourceLocation id();

    Optional<StructureHandle> createEmpty(ServerLevel hostLevel, StructurePose pose);

    Optional<StructureHandle> resolve(StructureRef reference);

    Optional<StructureHandle> load(StructureRef reference);

    boolean unload(StructureRef reference);
}
