package org.academy.api.server.ability.external;

import org.academy.api.server.ability.AbilityExecutionHandle;

public interface ExternalAbilityExecution extends AbilityExecutionHandle {
    enum State { RUNNING, COMPLETED, CANCELLED, FAILED }
    State state();
    String detail();
}
