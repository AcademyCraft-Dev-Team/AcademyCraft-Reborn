package org.academy.api.server.ability.external;

import org.academy.AcademyAbilityEffects;
import org.academy.api.server.ability.AbilityActorContext;

import java.util.Optional;

public final class ExternalAbilityService {
    private ExternalAbilityService() {
    }

    public static void registerProvider(ExternalAbilityProvider provider) {
        AcademyAbilityEffects.registerProvider(provider);
    }

    public static Optional<ExternalAbilityDescriptor> describe(AbilityActorContext actor,
                                                               ExternalAbilityRequest request) {
        return AcademyAbilityEffects.describe(actor, request);
    }

    public static ExternalAbilityPlan prepare(AbilityActorContext actor, ExternalAbilityAuthority authority,
                                              ExternalAbilityRequest request) {
        return AcademyAbilityEffects.prepare(actor, authority, request);
    }
}
