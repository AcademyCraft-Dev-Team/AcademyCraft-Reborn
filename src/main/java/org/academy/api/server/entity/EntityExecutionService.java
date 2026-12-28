package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.internal.server.entity.EntityExecutionRuntime;
import org.jspecify.annotations.Nullable;
import java.util.function.BooleanSupplier;

/** Server-authoritative, instance-bound death settlement with observable cleanup. */
public final class EntityExecutionService {
    private EntityExecutionService() {
    }

    public static @Nullable EntityExecutionHandle authorize(LivingEntity actor, LivingEntity target,
            DamageSource source, Identifier reason, int delayTicks) {
        return EntityExecutionRuntime.authorize(actor, target, source, reason, delayTicks);
    }

    public static @Nullable EntityExecutionHandle authorize(LivingEntity actor, LivingEntity target,
            DamageSource source, Identifier reason, int delayTicks, BooleanSupplier authorizationStillValid) {
        return EntityExecutionRuntime.authorize(actor, target, source, reason, delayTicks, authorizationStillValid);
    }

    /** Finish a loaded zero-health mob whose ordinary death procedure has stalled. */
    public static @Nullable EntityExecutionHandle finishStalledDeath(LivingEntity actor, Mob target,
            DamageSource source, Identifier reason, BooleanSupplier stillStalled) {
        return EntityExecutionRuntime.prepare(actor, target, source, reason, 1, stillStalled, true);
    }

    public static AutoCloseable registerProvider(EntityExecutionProvider provider) {
        return EntityExecutionRuntime.registerProvider(provider);
    }

    /** Completes only a lethal projection certified by a finished damage scope; no preparation skill is implied. */
    public static @Nullable EntityExecutionHandle completeLethalDamage(
            HealthDamageObservations.LethalReceipt receipt) {
        return EntityExecutionRuntime.completeLethalDamage(receipt);
    }

    public static boolean isPreparing(Entity entity) {
        return EntityExecutionRuntime.isPreparing(entity);
    }

    public static boolean isTerminal(Entity entity) {
        return EntityExecutionRuntime.isTerminal(entity);
    }

    public static boolean isDeathCommit(LivingEntity entity) {
        return EntityExecutionRuntime.isDeathCommit(entity);
    }

    public static boolean tryBeginDeathProcedure(LivingEntity entity) {
        return EntityExecutionRuntime.tryBeginDeathProcedure(entity);
    }

    public static void onDeathEvent(LivingEntity entity) {
        EntityExecutionRuntime.onDeathEvent(entity);
    }

    public static boolean tryBeginDeathLoot(LivingEntity entity) {
        return EntityExecutionRuntime.tryBeginDeathLoot(entity);
    }

    public static float readTerminalHealth(Entity entity, float health) {
        return isTerminal(entity) ? 0.0f : health;
    }

    public static float allowHealthWrite(Entity entity, float health) {
        return isTerminal(entity) ? 0.0f : health;
    }
}
