package org.academy.api.server.entity;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;

public final class ShieldSuppressionService {
    public static final int UNTIL_RELEASED = VitalSuppressionService.UNTIL_RELEASED;
    public static final ResourceLocation ABSORPTION = ResourceLocation.fromNamespaceAndPath("minecraft", "absorption");
    private ShieldSuppressionService() {}
    public interface Scope extends AutoCloseable { @Override void close(); }

    public static void register(ShieldPoolAdapter adapter) {
        provider().register(adapter);
    }

    public static ShieldSuppressionLease acquireCommitted(Entity subject, ResourceLocation source,
                                                           int durationTicks, float remaining) {
        return acquireCommitted(subject, source, durationTicks, ABSORPTION, remaining);
    }

    public static ShieldSuppressionLease acquireCommitted(Entity subject, ResourceLocation source,
                                                           int durationTicks, ResourceLocation pool, float remaining) {
        return provider().acquireCommitted(subject, source, durationTicks, pool, remaining);
    }

    public static ShieldSuppressionLease acquireExpected(Entity subject, ResourceLocation source,
                                                          int durationTicks, ResourceLocation pool, float remaining) {
        return provider().acquireExpected(subject, source, durationTicks, pool, remaining);
    }
    public static List<ShieldPoolSnapshot> snapshot(Entity subject) {
        return provider().snapshot(subject);
    }

    public static void declareDamage(Entity subject, ResourceLocation pool, DamageSource source, float damage) {
        provider().declareDamage(subject, pool, source, damage);
    }

    public static void declareDamage(Entity subject, ResourceLocation pool, DamageSource source, float before, float damage) {
        provider().declareDamage(subject, pool, source, before, damage);
    }

    public static float authoritativeAbsorption(LivingEntity subject) {
        return provider().authoritativeAbsorption(subject);
    }
    public static float projectedAbsorption(LivingEntity subject, float observed) {
        return projected(subject, ABSORPTION, observed);
    }
    public static float projected(Entity subject, ResourceLocation pool, float observed) {
        return provider().projected(subject, pool, observed);
    }
    public static float clampAbsorptionWrite(LivingEntity subject, float requested) {
        float ceiling = projectedAbsorption(subject, Float.NaN);
        return Float.isFinite(ceiling) ? Float.isFinite(requested) ? Math.clamp(requested, 0, ceiling) : ceiling : requested;
    }
    public static boolean isSuppressed(LivingEntity subject) {
        return Float.isFinite(projectedAbsorption(subject, Float.NaN));
    }
    public static boolean isRawRead(Entity subject) {
        return provider().isRawRead(subject);
    }
    public static <T> T rawRead(Entity subject, Supplier<T> reader) {
        return provider().rawRead(subject, reader);
    }
    public static void writeAbsorption(LivingEntity subject, float requested, DoubleConsumer writer) {
        provider().writeAbsorption(subject, requested, writer);
    }
    public static void recordCommittedAbsorption(LivingEntity subject, float accepted) {
        provider().recordCommittedAbsorption(subject, accepted);
    }
    public static void recordCommitted(Entity subject, ResourceLocation pool, float accepted) {
        provider().recordCommitted(subject, pool, accepted);
    }

    public static <T> T observeDamage(Entity subject, DamageSource source, Supplier<T> action) {
        return provider().observeDamage(subject, source, action);
    }
    public static Scope beginDamage(Entity subject, DamageSource source) {
        return provider().beginDamage(subject, source);
    }

    public static Scope beginDamage(Entity subject, DamageSource source, ResourceLocation pool, float damage) {
        return provider().beginDamage(subject, source, pool, damage);
    }

    public interface Provider {
        void register(ShieldPoolAdapter adapter);
        ShieldSuppressionLease acquireCommitted(Entity subject, ResourceLocation source,
                                                           int durationTicks, ResourceLocation pool, float remaining);
        ShieldSuppressionLease acquireExpected(Entity subject, ResourceLocation source,
                                                          int durationTicks, ResourceLocation pool, float remaining);
        List<ShieldPoolSnapshot> snapshot(Entity subject);
        void declareDamage(Entity subject, ResourceLocation pool, DamageSource source, float damage);
        void declareDamage(Entity subject, ResourceLocation pool, DamageSource source, float before, float damage);
        float authoritativeAbsorption(LivingEntity subject);
        float projected(Entity subject, ResourceLocation pool, float observed);
        boolean isRawRead(Entity subject);
        <T> T rawRead(Entity subject, Supplier<T> reader);
        void writeAbsorption(LivingEntity subject, float requested, DoubleConsumer writer);
        void recordCommittedAbsorption(LivingEntity subject, float accepted);
        void recordCommitted(Entity subject, ResourceLocation pool, float accepted);
        <T> T observeDamage(Entity subject, DamageSource source, Supplier<T> action);
        Scope beginDamage(Entity subject, DamageSource source);
        Scope beginDamage(Entity subject, DamageSource source, ResourceLocation pool, float damage);
    }

    private static volatile @Nullable Provider provider;

    private static Provider provider() {
        return Objects.requireNonNull(provider, "ShieldSuppressionService has not been initialized");
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("ShieldSuppressionService already initialized");
        provider = Objects.requireNonNull(implementation);
    }
}
