package org.academy.api.server.entity;

import java.util.List;
import java.util.UUID;

/** Independently observed settlement, index and provider cleanup results. */
public record EntityExecutionReceipt(UUID executionId, UUID targetId, boolean deathSettled,
                                     boolean worldReferencesRemain, List<String> providerReports,
                                     List<String> residualIndexes) {
    public EntityExecutionReceipt {
        providerReports = List.copyOf(providerReports);
        residualIndexes = List.copyOf(residualIndexes);
    }

    public EntityExecutionReceipt(UUID executionId, UUID targetId, boolean deathSettled,
                                  boolean worldReferencesRemain, List<String> providerReports) {
        this(executionId, targetId, deathSettled, worldReferencesRemain, providerReports, List.of());
    }
}
