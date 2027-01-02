package org.academy.api.server.ability.external;

import org.academy.api.server.ability.AbilityExecutionHandle;

public interface ExternalAbilityExecution extends AbilityExecutionHandle {
    State state();

    String detail();

    enum State {RUNNING, COMPLETED, CANCELLED, FAILED}
}
