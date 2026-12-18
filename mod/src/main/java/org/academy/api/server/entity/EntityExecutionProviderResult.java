package org.academy.api.server.entity;

import java.util.Objects;

public record EntityExecutionProviderResult(boolean survivalReferencesRemain, String detail) {
    public EntityExecutionProviderResult {
        Objects.requireNonNull(detail, "detail");
    }
}
