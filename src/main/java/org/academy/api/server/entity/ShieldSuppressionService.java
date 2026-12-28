package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.damagesource.DamageSource;
import org.academy.internal.server.entity.ShieldSuppressionRuntime;
import org.jspecify.annotations.Nullable;

import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import java.util.List;

/** Independent shield suppression. No shield operation writes or charges health. */
public final class ShieldSuppressionService {
    public static final int UNTIL_RELEASED = VitalSuppressionService.UNTIL_RELEASED;
    public static final Identifier ABSORPTION = Identifier.fromNamespaceAndPath("minecraft", "absorption");
    private ShieldSuppressionService() {}
    public interface Scope extends AutoCloseable { @Override void close(); }

    public static void register(ShieldPoolAdapter adapter) { ShieldSuppressionRuntime.register(adapter); }

    public static ShieldSuppressionLease acquireCommitted(Entity subject, Identifier source,
                                                           int durationTicks, float remaining) {
        return acquireCommitted(subject, source, durationTicks, ABSORPTION, remaining);
    }

    public static ShieldSuppressionLease acquireCommitted(Entity subject, Identifier source,
                                                           int durationTicks, Identifier pool, float remaining) {
        return ShieldSuppressionRuntime.acquireCommitted(subject, source, durationTicks, pool, remaining);
    }
    /** Authorized expected damage remains projected even if the pool refuses its physical write. */
    public static ShieldSuppressionLease acquireExpected(Entity subject, Identifier source,
                                                          int durationTicks, Identifier pool, float remaining) {
        return ShieldSuppressionRuntime.acquireExpected(subject, source, durationTicks, pool, remaining);
    }
    public static List<ShieldPoolSnapshot> snapshot(Entity subject) { return ShieldSuppressionRuntime.snapshot(subject); }
    /** Only verified pool-specific damage roots may declare this; it never fans damage out across all adapters. */
    public static void declareDamage(Entity subject, Identifier pool, DamageSource source, float damage) {
        ShieldSuppressionRuntime.declareDamage(subject, pool, source, damage);
    }
    /** Post-settlement form: before must have been captured before the original damage operation. */
    public static void declareDamage(Entity subject, Identifier pool, DamageSource source, float before, float damage) {
        ShieldSuppressionRuntime.declareDamage(subject, pool, source, before, damage);
    }

    public static float authoritativeAbsorption(LivingEntity subject) { return ShieldSuppressionRuntime.absorption(subject); }
    public static float projectedAbsorption(LivingEntity subject, float observed) {
        return projected(subject, ABSORPTION, observed);
    }
    public static float projected(Entity subject, Identifier pool, float observed) {
        return ShieldSuppressionRuntime.projected(subject, pool, observed);
    }
    public static float clampAbsorptionWrite(LivingEntity subject, float requested) {
        float ceiling = projectedAbsorption(subject, Float.NaN);
        return Float.isFinite(ceiling) ? Float.isFinite(requested) ? Math.clamp(requested, 0, ceiling) : ceiling : requested;
    }
    public static boolean isSuppressed(LivingEntity subject) {
        return Float.isFinite(projectedAbsorption(subject, Float.NaN));
    }
    public static boolean isRawRead(Entity subject) { return ShieldSuppressionRuntime.isRawRead(subject); }
    public static <T> T rawRead(Entity subject, Supplier<T> reader) {
        return ShieldSuppressionRuntime.rawRead(subject, reader);
    }
    public static void writeAbsorption(LivingEntity subject, float requested, DoubleConsumer writer) {
        ShieldSuppressionRuntime.writeAbsorption(subject, requested, writer);
    }
    public static void recordCommittedAbsorption(LivingEntity subject, float accepted) {
        ShieldSuppressionRuntime.recordCommitted(subject, ABSORPTION, accepted);
    }
    public static void recordCommitted(Entity subject, Identifier pool, float accepted) {
        ShieldSuppressionRuntime.recordCommitted(subject, pool, accepted);
    }
    /** Call inside HealthDamageObservations' source scope to include adapters and direct field writers. */
    public static <T extends @Nullable Object> T observeDamage(Entity subject, DamageSource source, Supplier<T> action) {
        return ShieldSuppressionRuntime.observeDamage(subject, source, action);
    }
    public static Scope beginDamage(Entity subject, DamageSource source) {
        return ShieldSuppressionRuntime.beginDamage(subject, source);
    }
    /** A proven pool-specific root: capture before, run original damage, then settle intent exactly once at close. */
    public static Scope beginDamage(Entity subject, DamageSource source, Identifier pool, float damage) {
        return ShieldSuppressionRuntime.beginExpectedDamage(subject, source, pool, damage);
    }
}
