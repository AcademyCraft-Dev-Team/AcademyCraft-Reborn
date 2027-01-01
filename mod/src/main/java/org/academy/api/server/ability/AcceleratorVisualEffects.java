package org.academy.api.server.ability;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public final class AcceleratorVisualEffects {
    private static volatile @Nullable Provider provider;

    private AcceleratorVisualEffects() {
    }

    public static void vectorAccelBurst(LivingEntity actor, Vec3 origin, Vec3 direction) {
        provider().vectorAccelBurst(actor, origin, direction);
    }

    public static void kineticThrowLift(LivingEntity actor, Vec3 bottomCenter, float radius) {
        provider().kineticThrowLift(actor, bottomCenter, radius);
    }

    public static void abyssSeparateLock(LivingEntity actor, LivingEntity target) {
        provider().abyssSeparateLock(actor, target);
    }

    public static void abyssSeparateFinish(LivingEntity actor, LivingEntity target) {
        provider().abyssSeparateFinish(actor, target);
    }

    private static Provider provider() {
        return Objects.requireNonNull(provider, "AcceleratorVisualEffects has not been initialized");
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("AcceleratorVisualEffects already initialized");
        provider = Objects.requireNonNull(implementation);
    }

    public interface Provider {
        void vectorAccelBurst(LivingEntity actor, Vec3 origin, Vec3 direction);

        void kineticThrowLift(LivingEntity actor, Vec3 bottomCenter, float radius);

        void abyssSeparateLock(LivingEntity actor, LivingEntity target);

        void abyssSeparateFinish(LivingEntity actor, LivingEntity target);
    }
}
