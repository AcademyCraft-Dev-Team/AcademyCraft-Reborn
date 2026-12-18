package org.academy.api.server.ability.vector;

import java.util.Objects;
import java.util.UUID;

public record VectorOperationPlan(UUID serverSession, UUID token) {
    public VectorOperationPlan {
        Objects.requireNonNull(serverSession);
        Objects.requireNonNull(token);
    }
}
