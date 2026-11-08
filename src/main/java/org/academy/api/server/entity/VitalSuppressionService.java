package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.server.entity.VitalSuppressionRuntime;

import java.util.function.DoublePredicate;
import java.util.function.Supplier;

/**
 * Source-owned limits on committed health. Reads are pure and zero is a valid terminal value.
 * Callers authorize and pay for their effect before acquiring a lease.
 */
public final class VitalSuppressionService {
    private VitalSuppressionService() {}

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
        return VitalSuppressionRuntime.acquireCommitted(subject, source, durationTicks, committedHealth);
    }

    /** Forced ceiling from a damage intent. Getter projection remains even if physical setters refuse it. */
    public static VitalSuppressionLease acquireExpected(LivingEntity subject, Identifier source,
                                                        int durationTicks, float remainingHealth) {
        return VitalSuppressionRuntime.acquireExpected(subject, source, durationTicks, remainingHealth);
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
