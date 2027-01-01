package org.academy.api.server.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public final class EntityDeathService {
    private static volatile @Nullable Provider provider;

    private EntityDeathService() {
    }

    public static boolean completeLethalDamage(ServerLevel level, LivingEntity target, DamageSource source) {
        return Objects.requireNonNull(provider, "EntityDeathService has not been initialized")
                .completeLethalDamage(level, target, source);
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("EntityDeathService already initialized");
        provider = Objects.requireNonNull(implementation);
    }

    public interface Provider {
        boolean completeLethalDamage(ServerLevel level, LivingEntity target, DamageSource source);
    }
}
