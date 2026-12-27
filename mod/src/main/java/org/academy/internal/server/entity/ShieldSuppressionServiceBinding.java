package org.academy.internal.server.entity;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.entity.ShieldPoolAdapter;
import org.academy.api.server.entity.ShieldPoolSnapshot;
import org.academy.api.server.entity.ShieldSuppressionLease;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.academy.api.server.entity.ShieldSuppressionService.Scope;

import java.util.List;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;

public final class ShieldSuppressionServiceBinding implements ShieldSuppressionService.Provider {
    @Override
    public void register(ShieldPoolAdapter adapter) {
        ShieldSuppressionRuntime.register(adapter);
    }

    @Override
    public ShieldSuppressionLease acquireCommitted(Entity subject, ResourceLocation source,
                                                           int durationTicks, ResourceLocation pool, float remaining) {
        return ShieldSuppressionRuntime.acquireCommitted(subject, source, durationTicks, pool, remaining);
    }

    @Override
    public ShieldSuppressionLease acquireExpected(Entity subject, ResourceLocation source,
                                                          int durationTicks, ResourceLocation pool, float remaining) {
        return ShieldSuppressionRuntime.acquireExpected(subject, source, durationTicks, pool, remaining);
    }

    @Override
    public List<ShieldPoolSnapshot> snapshot(Entity subject) {
        return ShieldSuppressionRuntime.snapshot(subject);
    }

    @Override
    public void declareDamage(Entity subject, ResourceLocation pool, DamageSource source, float damage) {
        ShieldSuppressionRuntime.declareDamage(subject, pool, source, damage);
    }

    @Override
    public void declareDamage(Entity subject, ResourceLocation pool, DamageSource source, float before, float damage) {
        ShieldSuppressionRuntime.declareDamage(subject, pool, source, before, damage);
    }

    @Override
    public float authoritativeAbsorption(LivingEntity subject) {
        return ShieldSuppressionRuntime.absorption(subject);
    }

    @Override
    public float projected(Entity subject, ResourceLocation pool, float observed) {
        return ShieldSuppressionRuntime.projected(subject, pool, observed);
    }

    @Override
    public boolean isRawRead(Entity subject) {
        return ShieldSuppressionRuntime.isRawRead(subject);
    }

    @Override
    public <T> T rawRead(Entity subject, Supplier<T> reader) {
        return ShieldSuppressionRuntime.rawRead(subject, reader);
    }

    @Override
    public void writeAbsorption(LivingEntity subject, float requested, DoubleConsumer writer) {
        ShieldSuppressionRuntime.writeAbsorption(subject, requested, writer);
    }

    @Override
    public void recordCommittedAbsorption(LivingEntity subject, float accepted) {
        ShieldSuppressionRuntime.recordCommitted(subject, ShieldSuppressionService.ABSORPTION, accepted);
    }

    @Override
    public void recordCommitted(Entity subject, ResourceLocation pool, float accepted) {
        ShieldSuppressionRuntime.recordCommitted(subject, pool, accepted);
    }

    @Override
    public <T> T observeDamage(Entity subject, DamageSource source, Supplier<T> action) {
        return ShieldSuppressionRuntime.observeDamage(subject, source, action);
    }

    @Override
    public Scope beginDamage(Entity subject, DamageSource source) {
        return ShieldSuppressionRuntime.beginDamage(subject, source);
    }

    @Override
    public Scope beginDamage(Entity subject, DamageSource source, ResourceLocation pool, float damage) {
        return ShieldSuppressionRuntime.beginExpectedDamage(subject, source, pool, damage);
    }
}
