package org.academy.internal.server.entity;

import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.entity.EntityExecutionService.*;
import org.academy.api.server.entity.*;

import net.minecraft.resources.Identifier;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.server.entity.EntityExecutionRuntime;
import org.jspecify.annotations.Nullable;
import java.util.function.BooleanSupplier;

public final class EntityExecutionServiceBinding implements EntityExecutionService.Provider {
    @Override
    public @Nullable EntityExecutionHandle authorize(LivingEntity actor, LivingEntity target,
            DamageSource source, Identifier reason, int delayTicks) {
        return EntityExecutionRuntime.authorize(actor, target, source, reason, delayTicks);
    }

    @Override
    public @Nullable EntityExecutionHandle authorize(LivingEntity actor, LivingEntity target,
            DamageSource source, Identifier reason, int delayTicks, BooleanSupplier authorizationStillValid) {
        return EntityExecutionRuntime.authorize(actor, target, source, reason, delayTicks, authorizationStillValid);
    }

    @Override
    public @Nullable EntityExecutionHandle finishStalledDeath(LivingEntity actor, net.minecraft.world.entity.Mob target,
            DamageSource source, Identifier reason, BooleanSupplier stillStalled) {
        return EntityExecutionRuntime.prepare(actor, target, source, reason, 1, stillStalled, true);
    }

    @Override
    public AutoCloseable registerProvider(EntityExecutionProvider provider) {
        return EntityExecutionRuntime.registerProvider(provider);
    }

    @Override
    public @Nullable EntityExecutionHandle completeLethalDamage(
            org.academy.api.server.damage.HealthDamageObservations.LethalReceipt receipt) {
        return EntityExecutionRuntime.completeLethalDamage(receipt);
    }

    @Override
    public boolean isPreparing(Entity entity) {
        return EntityExecutionRuntime.isPreparing(entity);
    }

    @Override
    public boolean isTerminal(Entity entity) {
        return EntityExecutionRuntime.isTerminal(entity);
    }

    @Override
    public boolean isDeathCommit(LivingEntity entity) {
        return EntityExecutionRuntime.isDeathCommit(entity);
    }

    @Override
    public boolean tryBeginDeathProcedure(LivingEntity entity) {
        return EntityExecutionRuntime.tryBeginDeathProcedure(entity);
    }

    @Override
    public void onDeathEvent(LivingEntity entity) {
        EntityExecutionRuntime.onDeathEvent(entity);
    }

    @Override
    public boolean tryBeginDeathLoot(LivingEntity entity) {
        return EntityExecutionRuntime.tryBeginDeathLoot(entity);
    }
}
