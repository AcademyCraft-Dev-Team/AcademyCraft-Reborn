package org.academy.api.server.ability.external;

import org.academy.api.server.ability.AbilityActorContext;

@FunctionalInterface
public interface ExternalAbilityAuthority {

    String rejectionReason(AbilityActorContext actor, ExternalAbilityRequest request);
}
