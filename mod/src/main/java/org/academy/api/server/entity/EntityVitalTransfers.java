package org.academy.api.server.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public final class EntityVitalTransfers {
    private static volatile @Nullable Provider provider;

    private EntityVitalTransfers() {
    }

    public static Scope begin(LivingEntity subject, ServerLevel destination) {
        return Objects.requireNonNull(provider, "EntityVitalTransfers has not been initialized")
                .begin(subject, destination);
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("EntityVitalTransfers already initialized");
        provider = Objects.requireNonNull(implementation);
    }

    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    public interface Provider {
        Scope begin(LivingEntity subject, ServerLevel destination);
    }
}
