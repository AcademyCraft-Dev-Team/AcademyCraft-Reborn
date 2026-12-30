package org.academy.internal.server.entity;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.entity.VitalSuppressionLease;
import org.academy.api.server.entity.VitalSuppressionService.Provider;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger;
import org.academy.internal.common.entitycontrol.BossBarSuppressionBridge;
import org.academy.internal.common.entitycontrol.EntityControlApi;

import java.util.function.DoublePredicate;
import java.util.function.Supplier;

public final class VitalSuppressionServiceBinding implements Provider {
    @Override
    public float protectedHealth(LivingEntity subject) {
        return VectorHealthLedger.protectedHealth(subject);
    }

    @Override
    public VitalSuppressionLease acquire(LivingEntity subject, ResourceLocation source, int durationTicks) {
        return VitalSuppressionRuntime.acquire(subject, source, durationTicks);
    }

    @Override
    public VitalSuppressionLease acquireCommitted(LivingEntity subject, ResourceLocation source,
                                                         int durationTicks, float committedHealth) {
        var lease = VitalSuppressionRuntime.acquireCommitted(subject, source, durationTicks, committedHealth);
        BossBarSuppressionBridge.syncBossBars(subject);
        return lease;
    }

    @Override
    public VitalSuppressionLease acquireExpected(LivingEntity subject, ResourceLocation source,
                                                        int durationTicks, float remainingHealth) {
        if ("calibrated_storage".equals(EntityControlApi.describeTrueHealthLocator(subject))
                && Float.isFinite(remainingHealth) && remainingHealth >= 0.0f) {
            float current = EntityControlApi.getAuthoritativeHealth(subject);
            if (Float.isFinite(current) && current > remainingHealth + 0.05f) {
                EntityControlApi.setTrueHealth(subject, remainingHealth);
            }
        }
        var lease = VitalSuppressionRuntime.acquireExpected(subject, source, durationTicks, remainingHealth);
        BossBarSuppressionBridge.syncBossBars(subject);
        return lease;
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
