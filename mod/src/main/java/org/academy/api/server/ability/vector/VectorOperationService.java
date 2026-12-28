package org.academy.api.server.ability.vector;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.academy.api.common.ability.vector.EffectDescriptor;
import org.academy.api.common.ability.vector.EffectHandle;
import org.academy.api.common.ability.vector.EffectObservation;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public final class VectorOperationService {
    private VectorOperationService() {}

    public static void registerProvider(ExternalEffectProvider provider) {
        provider().registerProvider(provider);
    }

    public static EffectDescriptor describe(Projectile projectile) {
        return provider().describe(projectile);
    }

    public static EffectObservation observe(Projectile projectile) {
        return provider().observe(projectile);
    }

    public static CompoundTag copyPersistentDataForNewProjectile(CompoundTag sourceData) {
        var copy = sourceData.copy();
        copy.remove("academy_vector_original_owner");
        copy.remove("academy_vector_original_owner_pickup");
        copy.remove("academy_vector_provider_controlled");
        return copy;
    }

    public static VectorOperationPreparation prepare(AbilityActorContext actor, VectorOperationAuthority authority,
                                                     EffectHandle effect, VectorOperationRequest request) {
        return provider().prepare(actor, authority, effect, request);
    }

    public static VectorOperationResult apply(AbilityActorContext actor, VectorOperationPlan plan) {
        return provider().apply(actor, plan);
    }

    public static boolean mayAffect(Projectile projectile, Entity target) {
        return provider().mayAffect(projectile, target);
    }

    public static void stop(@Nullable AbilityExecutionHandle handle) {
        if (handle != null) handle.stop();
    }

    public interface Provider {
        void registerProvider(ExternalEffectProvider provider);
        EffectDescriptor describe(Projectile projectile);
        EffectObservation observe(Projectile projectile);
        VectorOperationPreparation prepare(AbilityActorContext actor, VectorOperationAuthority authority,
                                                     EffectHandle effect, VectorOperationRequest request);
        VectorOperationResult apply(AbilityActorContext actor, VectorOperationPlan plan);
        boolean mayAffect(Projectile projectile, Entity target);
    }

    private static volatile @Nullable Provider provider;

    private static Provider provider() {
        return Objects.requireNonNull(provider, "VectorOperationService has not been initialized");
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("VectorOperationService already initialized");
        provider = Objects.requireNonNull(implementation);
    }
}
