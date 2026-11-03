package org.academy.api.server.ability.external;

/** Server-owned, single-use preflight result; callers settle their entry-point cost before start. */
public interface ExternalAbilityPlan {
    ExternalAbilityDescriptor descriptor();
    ExternalAbilityRequest request();
    /** Complete prepared lifetime, including any native preparation and cleanup phases. */
    default int lifetimeTicks() { return request().durationTicks(); }
    ExternalAbilityExecution start();
}
