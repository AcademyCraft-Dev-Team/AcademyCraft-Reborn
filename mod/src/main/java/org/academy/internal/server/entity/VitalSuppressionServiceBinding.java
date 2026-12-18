package org.academy.internal.server.entity;

import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.api.server.entity.VitalSuppressionService.*;
import org.academy.api.server.entity.*;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.server.entity.VitalSuppressionRuntime;

import java.util.function.DoublePredicate;
import java.util.function.Supplier;

public final class VitalSuppressionServiceBinding implements VitalSuppressionService.Provider {
    @Override
    public float protectedHealth(LivingEntity subject) {
        return org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger.protectedHealth(subject);
    }

    @Override
    public VitalSuppressionLease acquire(LivingEntity subject, Identifier source, int durationTicks) {
        return VitalSuppressionRuntime.acquire(subject, source, durationTicks);
    }

    @Override
    public VitalSuppressionLease acquireCommitted(LivingEntity subject, Identifier source,
                                                         int durationTicks, float committedHealth) {
        return VitalSuppressionRuntime.acquireCommitted(subject, source, durationTicks, committedHealth);
    }

    @Override
    public VitalSuppressionLease acquireExpected(LivingEntity subject, Identifier source,
                                                        int durationTicks, float remainingHealth) {
        return VitalSuppressionRuntime.acquireExpected(subject, source, durationTicks, remainingHealth);
    }

    @Override
    public float projectedHealth(LivingEntity subject, float observed) {
        return VitalSuppressionRuntime.projectedHealth(subject, observed);
    }

    @Override
    public boolean isRawRead(LivingEntity subject) {
        return VitalSuppressionRuntime.isRawRead(subject);
    }

    @Override
    public <T> T rawRead(LivingEntity subject, Supplier<T> reader) {
        return VitalSuppressionRuntime.rawRead(subject, reader);
    }

    @Override
    public float clampHealthWrite(LivingEntity subject, float requested) {
        return VitalSuppressionRuntime.clampHealthWrite(subject, requested);
    }

    @Override
    public boolean commitHealthWrite(LivingEntity subject, float requested, DoublePredicate writer) {
        return VitalSuppressionRuntime.commitHealthWrite(subject, requested, writer);
    }

    @Override
    public void recordCommittedHealth(LivingEntity subject, float health) {
        VitalSuppressionRuntime.recordCommittedHealth(subject, health);
    }
}
