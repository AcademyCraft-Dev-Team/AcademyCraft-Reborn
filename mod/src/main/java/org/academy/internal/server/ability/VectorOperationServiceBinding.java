package org.academy.internal.server.ability;

import org.academy.api.server.ability.vector.VectorOperationService;
import org.academy.api.server.ability.vector.VectorOperationService.*;
import org.academy.api.server.ability.vector.*;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.academy.api.common.ability.vector.EffectDescriptor;
import org.academy.api.common.ability.vector.EffectHandle;
import org.academy.api.common.ability.vector.EffectObservation;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.internal.common.ability.accelerator.vector.VectorOperationRuntime;

public final class VectorOperationServiceBinding implements VectorOperationService.Provider {
    @Override
    public void registerProvider(ExternalEffectProvider provider) {
        VectorOperationRuntime.register(provider);
    }

    @Override
    public EffectDescriptor describe(Projectile projectile) {
        return VectorOperationRuntime.describe(projectile);
    }

    @Override
    public EffectObservation observe(Projectile projectile) {
        return VectorOperationRuntime.observe(projectile);
    }

    @Override
    public VectorOperationPreparation prepare(AbilityActorContext actor, VectorOperationAuthority authority,
                                                     EffectHandle effect, VectorOperationRequest request) {
        return VectorOperationRuntime.prepare(actor, authority, effect, request);
    }

    @Override
    public VectorOperationResult apply(AbilityActorContext actor, VectorOperationPlan plan) {
        return VectorOperationRuntime.apply(actor, plan);
    }

    @Override
    public boolean mayAffect(Projectile projectile, Entity target) {
        return VectorOperationRuntime.mayAffect(projectile, target);
    }
}
