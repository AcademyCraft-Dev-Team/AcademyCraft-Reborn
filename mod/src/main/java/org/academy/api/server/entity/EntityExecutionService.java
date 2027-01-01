package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.academy.api.server.damage.HealthDamageObservations;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.BooleanSupplier;

public final class EntityExecutionService {
    private static volatile @Nullable Provider provider;

    private EntityExecutionService() {
    }

    public static @Nullable EntityExecutionHandle authorize(LivingEntity actor, LivingEntity target,
                                                            DamageSource source, Identifier reason, int delayTicks) {
        return provider().authorize(actor, target, source, reason, delayTicks);
    }

    public static @Nullable EntityExecutionHandle authorize(LivingEntity actor, LivingEntity target,
                                                            DamageSource source, Identifier reason, int delayTicks, BooleanSupplier authorizationStillValid) {
        return provider().authorize(actor, target, source, reason, delayTicks, authorizationStillValid);
    }

    public static @Nullable EntityExecutionHandle finishStalledDeath(LivingEntity actor, Mob target,
                                                                     DamageSource source, Identifier reason, BooleanSupplier stillStalled) {
        return provider().finishStalledDeath(actor, target, source, reason, stillStalled);
    }

    public static AutoCloseable registerProvider(EntityExecutionProvider provider) {
        return provider().registerProvider(provider);
    }

    public static @Nullable EntityExecutionHandle completeLethalDamage(
            HealthDamageObservations.LethalReceipt receipt) {
        return provider().completeLethalDamage(receipt);
    }

    public static boolean isPreparing(Entity entity) {
        return provider().isPreparing(entity);
    }

    public static boolean isTerminal(Entity entity) {
        return provider().isTerminal(entity);
    }

    public static boolean isDeathCommit(LivingEntity entity) {
        return provider().isDeathCommit(entity);
    }

    public static boolean tryBeginDeathProcedure(LivingEntity entity) {
        return provider().tryBeginDeathProcedure(entity);
    }

    public static void onDeathEvent(LivingEntity entity) {
        provider().onDeathEvent(entity);
    }

    public static boolean tryBeginDeathLoot(LivingEntity entity) {
        return provider().tryBeginDeathLoot(entity);
    }

    public static float readTerminalHealth(Entity entity, float health) {
        return isTerminal(entity) ? 0.0f : health;
    }

    public static float allowHealthWrite(Entity entity, float health) {
        return isTerminal(entity) ? 0.0f : health;
    }

    private static Provider provider() {
        return Objects.requireNonNull(provider, "EntityExecutionService has not been initialized");
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("EntityExecutionService already initialized");
        provider = Objects.requireNonNull(implementation);
    }

    public interface Provider {
        @Nullable EntityExecutionHandle authorize(LivingEntity actor, LivingEntity target,
                                                  DamageSource source, Identifier reason, int delayTicks);

        @Nullable EntityExecutionHandle authorize(LivingEntity actor, LivingEntity target,
                                                  DamageSource source, Identifier reason, int delayTicks, BooleanSupplier authorizationStillValid);

        @Nullable EntityExecutionHandle finishStalledDeath(LivingEntity actor, Mob target,
                                                           DamageSource source, Identifier reason, BooleanSupplier stillStalled);

        AutoCloseable registerProvider(EntityExecutionProvider provider);

        @Nullable EntityExecutionHandle completeLethalDamage(
                HealthDamageObservations.LethalReceipt receipt);

        boolean isPreparing(Entity entity);

        boolean isTerminal(Entity entity);

        boolean isDeathCommit(LivingEntity entity);

        boolean tryBeginDeathProcedure(LivingEntity entity);

        void onDeathEvent(LivingEntity entity);

        boolean tryBeginDeathLoot(LivingEntity entity);
    }
}
