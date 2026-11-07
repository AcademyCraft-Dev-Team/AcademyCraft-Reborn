package org.academy.api.server.entity;

import org.academy.api.server.ability.AbilityExecutionHandle;

import java.util.UUID;

public interface EntityExecutionHandle extends AbilityExecutionHandle {
    UUID executionId();
    EntityExecutionState state();
    EntityExecutionReceipt receipt();

    /** Cancellation is effective only before the irreversible death commit. */
    void cancel();

    @Override
    default void stop() {
        cancel();
    }
}
