package org.academy.api.server.ability.external;

public interface ExternalAbilityPlan {
    ExternalAbilityDescriptor descriptor();

    ExternalAbilityRequest request();

    default int lifetimeTicks() {
        return request().durationTicks();
    }

    ExternalAbilityExecution start();
}
