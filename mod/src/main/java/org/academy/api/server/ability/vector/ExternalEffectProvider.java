package org.academy.api.server.ability.vector;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.projectile.Projectile;
import org.academy.api.common.ability.vector.EffectDescriptor;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;

import java.util.Optional;

public interface ExternalEffectProvider {
    Identifier id();

    default int priority() {
        return 0;
    }

    Optional<EffectDescriptor> describe(Projectile projectile);

    default long bindingGeneration(Projectile projectile) {
        return 0;
    }

    default String rejectionReason(AbilityActorContext actor, Projectile projectile, VectorOperationRequest request) {
        return "";
    }

    AbilityExecutionHandle start(AbilityActorContext actor, Projectile projectile, VectorOperationRequest request);
}
