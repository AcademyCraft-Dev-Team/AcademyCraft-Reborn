package org.academy.api.server.entity;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.DoublePredicate;
import java.util.function.Supplier;

public final class VitalSuppressionService {

    public static final int UNTIL_RELEASED = -1;
    private VitalSuppressionService() {}

    public static float protectedHealth(LivingEntity subject) {
        return provider().protectedHealth(subject);
    }

    public static @Nullable VitalSuppressionLease suppressDamageIntent(LivingDamageIntentEvent event,
            ResourceLocation source, int durationTicks, LivingEntity actor, BooleanSupplier stillAuthorized) {
        if (event.wasProjectedBy(source)) return null;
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
                    ResourceLocation.fromNamespaceAndPath(source.getNamespace(), source.getPath() + "/lethal_damage"),
                    () -> lease.isActive() && stillAuthorized.getAsBoolean());
        }
        return lease;
    }

    public static VitalSuppressionLease acquire(LivingEntity subject, ResourceLocation source, int durationTicks) {
        return provider().acquire(subject, source, durationTicks);
    }

    public static VitalSuppressionLease acquireCommitted(LivingEntity subject, ResourceLocation source,
                                                         int durationTicks, float committedHealth) {
        return provider().acquireCommitted(subject, source, durationTicks, committedHealth);
    }

    public static VitalSuppressionLease acquireExpected(LivingEntity subject, ResourceLocation source,
                                                        int durationTicks, float remainingHealth) {
        return provider().acquireExpected(subject, source, durationTicks, remainingHealth);
    }

    public static float projectedHealth(LivingEntity subject, float observed) {
        return provider().projectedHealth(subject, observed);
    }

    public static boolean isRawRead(LivingEntity subject) {
        return provider().isRawRead(subject);
    }

    public static <T> T rawRead(LivingEntity subject, Supplier<T> reader) {
        return provider().rawRead(subject, reader);
    }

    public static float clampHealthWrite(LivingEntity subject, float requested) {
        return provider().clampHealthWrite(subject, requested);
    }

    public static boolean commitHealthWrite(LivingEntity subject, float requested, DoublePredicate writer) {
        return provider().commitHealthWrite(subject, requested, writer);
    }

    public static void recordCommittedHealth(LivingEntity subject, float health) {
        provider().recordCommittedHealth(subject, health);
    }

    public static boolean isSuppressed(LivingEntity subject) {
        return Float.isFinite(projectedHealth(subject, Float.NaN));
    }

    public interface Provider {
        float protectedHealth(LivingEntity subject);
        VitalSuppressionLease acquire(LivingEntity subject, ResourceLocation source, int durationTicks);
        VitalSuppressionLease acquireCommitted(LivingEntity subject, ResourceLocation source,
                                                         int durationTicks, float committedHealth);
        VitalSuppressionLease acquireExpected(LivingEntity subject, ResourceLocation source,
                                                        int durationTicks, float remainingHealth);
        float projectedHealth(LivingEntity subject, float observed);
        boolean isRawRead(LivingEntity subject);
        <T> T rawRead(LivingEntity subject, Supplier<T> reader);
        float clampHealthWrite(LivingEntity subject, float requested);
        boolean commitHealthWrite(LivingEntity subject, float requested, DoublePredicate writer);
        void recordCommittedHealth(LivingEntity subject, float health);
    }

    private static volatile @Nullable Provider provider;

    private static Provider provider() {
        return Objects.requireNonNull(provider, "VitalSuppressionService has not been initialized");
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("VitalSuppressionService already initialized");
        provider = Objects.requireNonNull(implementation);
    }
}
