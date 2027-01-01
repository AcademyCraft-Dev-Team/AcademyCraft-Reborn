package org.academy.api.server.ability.accelerator;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.AbilityActorContext;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Predicate;

public final class VectorCombatEffects {
    private static volatile @Nullable Provider provider;

    private VectorCombatEffects() {
    }

    public static void blast(AbilityActorContext actor, Predicate<LivingEntity> permitted) {
        provider().blast(actor, permitted);
    }

    public static void blackSweep(AbilityActorContext actor, Predicate<LivingEntity> permitted, LivingEntity target) {
        provider().blackSweep(actor, permitted, target);
    }

    public static void shockwave(AbilityActorContext actor, Vec3 center, Vec3 direction, int strength,
                                 Predicate<LivingEntity> permitted) {
        provider().shockwave(actor, center, direction, strength, permitted);
    }

    public static void stomp(AbilityActorContext actor, Vec3 ground, Predicate<LivingEntity> permitted) {
        provider().stomp(actor, ground, permitted);
    }

    public static void hit(AbilityActorContext actor, LivingEntity target, float damage) {
        provider().hit(actor, target, damage);
    }

    public static void reverseBloodflow(AbilityActorContext actor, LivingEntity target) {
        provider().reverseBloodflow(actor, target);
    }

    public static @Nullable PlasmaCharge chargePlasma(AbilityActorContext actor, Vec3 focus, float volume) {
        return provider().chargePlasma(actor, focus, volume);
    }

    private static Provider provider() {
        return Objects.requireNonNull(provider, "VectorCombatEffects has not been initialized");
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("VectorCombatEffects already initialized");
        provider = Objects.requireNonNull(implementation);
    }

    public interface PlasmaCharge extends AutoCloseable {
        void update(Vec3 focus, int chargeTicks);

        void fire(Vec3 target, Predicate<LivingEntity> permitted);

        @Override
        void close();
    }

    public interface Provider {
        void blast(AbilityActorContext actor, Predicate<LivingEntity> permitted);

        void blackSweep(AbilityActorContext actor, Predicate<LivingEntity> permitted, LivingEntity target);

        void shockwave(AbilityActorContext actor, Vec3 center, Vec3 direction, int strength,
                       Predicate<LivingEntity> permitted);

        void stomp(AbilityActorContext actor, Vec3 ground, Predicate<LivingEntity> permitted);

        void hit(AbilityActorContext actor, LivingEntity target, float damage);

        void reverseBloodflow(AbilityActorContext actor, LivingEntity target);

        @Nullable PlasmaCharge chargePlasma(AbilityActorContext actor, Vec3 focus, float volume);
    }
}
