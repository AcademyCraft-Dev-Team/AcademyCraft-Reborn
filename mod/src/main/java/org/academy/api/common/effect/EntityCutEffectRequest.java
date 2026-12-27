package org.academy.api.common.effect;

import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.UUID;

public record EntityCutEffectRequest(UUID sessionId, UUID targetId, ResourceLocation dimension, int entityId,
                                     Phase phase, CutPlane plane, long expiresAtGameTime) {
    public EntityCutEffectRequest {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(plane, "plane");
        if (entityId < 0 || expiresAtGameTime < 0) {
            throw new IllegalArgumentException("Invalid cut effect identity or expiry");
        }
    }

    public enum Phase {
        PREPARE,
        COMMIT,
        CANCEL
    }
}
