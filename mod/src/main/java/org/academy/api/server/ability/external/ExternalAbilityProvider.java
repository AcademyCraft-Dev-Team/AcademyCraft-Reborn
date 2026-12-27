package org.academy.api.server.ability.external;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;

import java.util.Optional;

public interface ExternalAbilityProvider {
    ResourceLocation id();
    Optional<ExternalAbilityDescriptor> describe(AbilityActorContext actor, String abilityId);
    Prepared prepare(AbilityActorContext actor, ExternalAbilityRequest request);

    interface Prepared {

        long generation();

        default int lifetimeTicks(int requestedDurationTicks) { return requestedDurationTicks; }

        AbilityExecutionHandle start();
    }
}
