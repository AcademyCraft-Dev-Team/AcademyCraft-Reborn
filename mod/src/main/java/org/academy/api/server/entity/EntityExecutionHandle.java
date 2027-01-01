package org.academy.api.server.entity;

import org.academy.api.server.ability.AbilityExecutionHandle;

import java.util.UUID;

public interface EntityExecutionHandle extends AbilityExecutionHandle {
    UUID executionId();

    EntityExecutionState state();

    EntityExecutionReceipt receipt();

    void cancel();

    @Override
    default void stop() {
        cancel();
    }
}
