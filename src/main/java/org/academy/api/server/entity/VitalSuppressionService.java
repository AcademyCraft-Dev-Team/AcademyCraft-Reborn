package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger;
import org.academy.internal.common.entitycontrol.BossBarSuppressionBridge;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.server.entity.VitalSuppressionRuntime;

import java.util.function.DoublePredicate;
import java.util.function.Supplier;
import java.util.function.BooleanSupplier;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.api.server.damage.HealthDamageObservations;
import org.jspecify.annotations.Nullable;

/**
 * Source-owned limits on committed health. Reads are pure and zero is a valid terminal value.
 * Callers authorize and pay for their effect before acquiring a lease.
 */
public final class VitalSuppressionService {
    /** Source-owned lifetime, released explicitly by the owning ability. */
    public static final int UNTIL_RELEASED = -1;
    private VitalSuppressionService() {}

    /** Last accepted health while full vector protection is armed. NaN selects the ordinary reader. */
    public static float protectedHealth(LivingEntity subject) {
        return VectorHealthLedger.protectedHealth(subject);
    }

    /** Applies an authorized damage intent as a source-owned ceiling and defers lethal completion. */
    public static @Nullable VitalSuppressionLease suppressDamageIntent(LivingDamageIntentEvent event,
            Identifier source, int durationTicks, LivingEntity actor, BooleanSupplier stillAuthorized) {
        if (!(HealthDamageObservations.admittedDamage(event.getEntity(), event.source(), event.damage())
                >= event.damage())) return null;
        float absorbed = event.bypassAbsorption() ? 0 : Math.min(event.beforeAbsorption(), event.damage());
        float loss = Math.max(0, event.damage() - absorbed);
        float before = event.beforeHealth();
        if (before == Float.POSITIVE_INFINITY) before = event.getEntity().getMaxHealth();
        if (!(loss > 0) || !Float.isFinite(loss) || !Float.isFinite(before) || !(before > 0)) return null;
        var lease = acquireExpected(event.getEntity(), source, durationTicks, Math.max(0, before - loss));
        if (lease.isActive()) {
            event.markProjectionApplied(source);
            HealthDamageObservations.deferLethalCompletion(event, actor,
                    Identifier.fromNamespaceAndPath(source.getNamespace(), source.getPath() + "/lethal_damage"),
                    () -> lease.isActive() && stillAuthorized.getAsBoolean());
        }
        return lease;
    }

    public static VitalSuppressionLease acquire(LivingEntity subject, Identifier source, int durationTicks) {
        return VitalSuppressionRuntime.acquire(subject, source, durationTicks);
    }

    /**
     * Acquires from an accepted, post-protection health receipt, including a constant getter.
     * A declared damage amount is not a receipt. The lease remains inactive if real storage and
     * the direct health reader cannot be reconciled to the accepted value.
     */
    public static VitalSuppressionLease acquireCommitted(LivingEntity subject, Identifier source,
                                                         int durationTicks, float committedHealth) {
        var lease = VitalSuppressionRuntime.acquireCommitted(subject, source, durationTicks, committedHealth);
        BossBarSuppressionBridge.syncBossBars(subject);
        return lease;
    }

    /** Forced ceiling from a damage intent. Getter projection remains even if physical setters refuse it. */
    public static VitalSuppressionLease acquireExpected(LivingEntity subject, Identifier source,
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

    /** Returns NaN when no projection applies, including the subject's raw-read scope. */
    public static float projectedHealth(LivingEntity subject, float observed) {
        return VitalSuppressionRuntime.projectedHealth(subject, observed);
    }

    public static boolean isRawRead(LivingEntity subject) {
        return VitalSuppressionRuntime.isRawRead(subject);
    }

    /** Bypasses read projection for this object on this thread, without bypassing write limits. */
    public static <T> T rawRead(LivingEntity subject, Supplier<T> reader) {
        return VitalSuppressionRuntime.rawRead(subject, reader);
    }

    public static float clampHealthWrite(LivingEntity subject, float requested) {
        return VitalSuppressionRuntime.clampHealthWrite(subject, requested);
    }

    /** Writer must return true only after the bounded physical value was actually accepted. */
    public static boolean commitHealthWrite(LivingEntity subject, float requested, DoublePredicate writer) {
        return VitalSuppressionRuntime.commitHealthWrite(subject, requested, writer);
    }

    /** Explicit adapter receipt for an already accepted, post-protection health submission. */
    public static void recordCommittedHealth(LivingEntity subject, float health) {
        VitalSuppressionRuntime.recordCommittedHealth(subject, health);
    }

    public static boolean isSuppressed(LivingEntity subject) {
        return Float.isFinite(projectedHealth(subject, Float.NaN));
    }
}
