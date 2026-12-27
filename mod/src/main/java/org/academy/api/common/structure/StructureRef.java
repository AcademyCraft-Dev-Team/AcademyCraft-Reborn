package org.academy.api.common.structure;

import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.UUID;

public record StructureRef(UUID id, ResourceLocation dimension, ResourceLocation backend, long generation) {
    public static final ResourceLocation LEGACY_ENTITY_BACKEND =
            ResourceLocation.fromNamespaceAndPath("academy", "legacy_entity");

    public StructureRef {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(backend, "backend");
        if (generation < 0) throw new IllegalArgumentException("generation cannot be negative");
    }
}
