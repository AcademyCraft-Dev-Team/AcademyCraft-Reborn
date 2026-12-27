package org.academy.api.common.ability.vector;

import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.Set;

public record EffectDescriptor(ResourceLocation effectId, ResourceLocation providerId,
                               Set<EffectOperation> operations, EffectFidelity fidelity, String detail) {
    public EffectDescriptor {
        Objects.requireNonNull(effectId);
        Objects.requireNonNull(providerId);
        operations = Set.copyOf(operations);
        Objects.requireNonNull(fidelity);
        Objects.requireNonNull(detail);
        if (!operations.contains(EffectOperation.OBSERVE)) {
            throw new IllegalArgumentException("An effect must be observable");
        }
        if (fidelity == EffectFidelity.OBSERVATION_ONLY && operations.size() != 1) {
            throw new IllegalArgumentException("Observation alone cannot authorize mutation");
        }
    }

    public boolean supports(EffectOperation operation) {
        return operations.contains(operation);
    }
}
