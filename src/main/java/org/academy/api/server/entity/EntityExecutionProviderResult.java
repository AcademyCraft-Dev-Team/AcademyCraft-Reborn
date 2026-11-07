package org.academy.api.server.entity;

import java.util.Objects;

/** A provider reports only references and protections it can actually inspect. */
public record EntityExecutionProviderResult(boolean survivalReferencesRemain, String detail) {
    public EntityExecutionProviderResult {
        Objects.requireNonNull(detail, "detail");
    }
}
