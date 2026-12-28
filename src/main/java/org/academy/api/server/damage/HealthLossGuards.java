package org.academy.api.server.damage;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.ability.AbilityResourceAccount;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.internal.common.entitycontrol.HealthOffsetAccess;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.util.WeakIdentityMap;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.DoublePredicate;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Resource-backed protection at health submission, shared by normal and true-health writers. */
public final class HealthLossGuards {
    private static final WeakIdentityMap<LivingEntity, Map<Identifier, Protection>> PROTECTIONS = new WeakIdentityMap<>();
    private static final ThreadLocal<Set<LivingEntity>> WRITING = ThreadLocal.withInitial(
            () -> Collections.newSetFromMap(new IdentityHashMap<>()));
    private static final ThreadLocal<Map<LivingEntity, List<DeathProtection>>> DEATH_PROTECTIONS =
            ThreadLocal.withInitial(IdentityHashMap::new);

    private HealthLossGuards() {}

    /** Pure capability query for compatible custom-health getter and setter adapters. */
    public static boolean hasProtection(LivingEntity subject) {
        var protections = protections(subject);
        if (subject.level().isClientSide() || EntityExecutionService.isTerminal(subject) || protections == null) return false;
        for (var protection : protections.values()) {
            if (protection.active.getAsBoolean()) return true;
        }
        return false;
    }

    public record Resolution(double health, double absorbed, double cost, boolean fullyAbsorbed) {}

    @FunctionalInterface
    public interface LossPolicy {
        Resolution resolve(double current, double requested, double available);
    }

    public record ProtectedResult<T>(T value, boolean preventedDeath) {}

    /**
     * Protects only lethal health submissions made by this synchronous action, after resource
     * absorption. Does not heal, affect nonlethal hits or leave invulnerability on the subject.
     * A cancelled/rejected write never reports a prevented death. Server thread only.
     */
    public static <T> ProtectedResult<T> protectDeath(LivingEntity subject, float remainingHealth, Supplier<T> action) {
        if (!Float.isFinite(remainingHealth) || remainingHealth <= 0) {
            throw new IllegalArgumentException("Remaining health must be positive and finite");
        }
        var protection = new DeathProtection(remainingHealth);
        var scopes = DEATH_PROTECTIONS.get().computeIfAbsent(subject, _ -> new ArrayList<>());
        scopes.add(protection);
        try {
            return new ProtectedResult<>(action.get(), protection.prevented);
        } finally {
            scopes.remove(protection);
            if (scopes.isEmpty()) DEATH_PROTECTIONS.get().remove(subject);
            if (DEATH_PROTECTIONS.get().isEmpty()) DEATH_PROTECTIONS.remove();
        }
    }

    public static Resolution resolve(double current, double requested, double available, double costPerHealth) {
        if (!Double.isFinite(current) || !Double.isFinite(requested)
                || !Double.isFinite(available) || !Double.isFinite(costPerHealth) || costPerHealth <= 0) {
            return new Resolution(requested, 0, 0, false);
        }
        var loss = Math.max(0, current - Math.max(0, requested));
        var absorbed = Math.min(loss, Math.max(0, available) / costPerHealth);
        return new Resolution(Math.max(0, requested) + absorbed, absorbed, absorbed * costPerHealth,
                loss > 0 && absorbed + 1.0E-6 >= loss);
    }

    public static void set(LivingEntity subject, Identifier source, AbilityResourceAccount account,
                           double costPerHealth, boolean enabled) {
        set(subject, source, account, costPerHealth, enabled, _ -> {});
    }

    /** Reports only successfully committed protection, never previews or refunded health writes. */
    public static void set(LivingEntity subject, Identifier source, AbilityResourceAccount account,
                           double costPerHealth, boolean enabled, Consumer<Resolution> onAbsorbed) {
        set(subject, source, account, costPerHealth, enabled, onAbsorbed, () -> true);
    }

    /** The active predicate must be pure and must not query this subject's guarded health. */
    public static void set(LivingEntity subject, Identifier source, AbilityResourceAccount account,
                           double costPerHealth, boolean enabled, Consumer<Resolution> onAbsorbed,
                           BooleanSupplier active) {
        if (!enabled) {
            remove(subject, source);
            return;
        }
        if (!Double.isFinite(costPerHealth) || costPerHealth <= 0) throw new IllegalArgumentException("Invalid health cost");
        set(subject, source, account, (current, requested, available) ->
                resolve(current, requested, available, costPerHealth), onAbsorbed, active);
    }

    public static void set(LivingEntity subject, Identifier source, AbilityResourceAccount account,
                           LossPolicy policy, Consumer<Resolution> onAbsorbed, BooleanSupplier active) {
        if (subject.level().isClientSide()) return;
        PROTECTIONS.computeIfAbsent(subject, _ -> new LinkedHashMap<>())
                .put(source, new Protection(account, policy, onAbsorbed, active));
    }

    public static void remove(LivingEntity subject, Identifier source) {
        var protections = protections(subject);
        if (protections != null) {
            protections.remove(source);
            if (protections.isEmpty()) PROTECTIONS.remove(subject);
        }
    }

    /** Side-effect-free; suitable for admission checks. */
    public static float preview(LivingEntity subject, float current, float requested) {
        if (EntityExecutionService.isTerminal(subject)) return 0.0f;
        if (WRITING.get().contains(subject) || subject.level().isClientSide()) return requested;
        var protections = protections(subject);
        current = effectiveCurrent(subject, current);
        var result = requested;
        if (protections != null) for (var protection : protections.values()) {
            if (!protection.active.getAsBoolean()) continue;
            result = (float) protection.policy.resolve(current, result, protection.account.current()).health();
        }
        return protectLethalSubmission(subject, current, result);
    }

    /** Writer returns true only when it accepted the protected value. Nested writers do not repay. */
    public static boolean commit(LivingEntity subject, float current, float requested, DoublePredicate writer) {
        if (EntityExecutionService.isTerminal(subject)) return writer.test(0.0f);
        if (subject.level().isClientSide() || WRITING.get().contains(subject)
                || !Float.isFinite(current) || !Float.isFinite(requested) || requested >= current) {
            return writer.test(requested);
        }
        var protections = protections(subject);
        if ((protections == null || protections.isEmpty()) && !DEATH_PROTECTIONS.get().containsKey(subject)) {
            return writer.test(requested);
        }
        current = effectiveCurrent(subject, current);
        if (requested >= current) return writer.test(requested);
        var paid = new ArrayList<Payment>();
        var result = requested;
        var success = false;
        WRITING.get().add(subject);
        try {
            if (protections != null) for (var protection : List.copyOf(protections.values())) {
                if (!protection.active.getAsBoolean()) continue;
                var resolution = protection.policy.resolve(current, result, protection.account.current());
                if (!(resolution.absorbed() > 0)) continue;
                var debit = resolution.cost() > 0 ? protection.account.debit(resolution.cost()) : null;
                if (resolution.cost() == 0 || debit != null) {
                    paid.add(new Payment(protection, resolution, debit));
                    result = (float) resolution.health();
                }
            }
            var protectedResult = protectLethalSubmission(subject, current, result);
            success = writer.test(protectedResult);
            if (success && protectedResult > result) {
                for (var protection : DEATH_PROTECTIONS.get().get(subject)) protection.prevented = true;
            }
            return success;
        } finally {
            for (var payment : paid) {
                if (payment.debit == null) continue;
                if (success) payment.debit.commit();
                else payment.debit.rollback();
            }
            WRITING.get().remove(subject);
            if (WRITING.get().isEmpty()) WRITING.remove();
            if (success) for (var payment : paid) payment.protection.onAbsorbed.accept(payment.resolution);
        }
    }

    /** Internal maintenance/reconciliation; callers must not use this to submit a new attack. */
    public static <T extends @Nullable Object> T maintenance(LivingEntity subject, Supplier<T> action) {
        var added = WRITING.get().add(subject);
        try { return action.get(); }
        finally {
            if (added) WRITING.get().remove(subject);
            if (WRITING.get().isEmpty()) WRITING.remove();
        }
    }

    private static float effectiveCurrent(LivingEntity subject, float rawCurrent) {
        if (((HealthOffsetAccess) subject).academy$getHealthOffset() == null) return rawCurrent;
        // An existing projection is already committed damage, not a fresh bill for this resource.
        return Math.min(rawCurrent, TrueHealthOffsetRuntime.effectiveHealth(subject));
    }

    private static float protectLethalSubmission(LivingEntity subject, float current, float requested) {
        var protections = DEATH_PROTECTIONS.get().get(subject);
        if (protections == null || !Float.isFinite(current) || !Float.isFinite(requested)
                || current <= 0 || requested > 0) return requested;
        var remaining = 0.0f;
        for (var protection : protections) remaining = Math.max(remaining, protection.remainingHealth);
        return Math.min(current, remaining);
    }

    private static final class DeathProtection {
        private final float remainingHealth;
        private boolean prevented;

        private DeathProtection(float remainingHealth) { this.remainingHealth = remainingHealth; }
    }

    private static @Nullable Map<Identifier, Protection> protections(LivingEntity subject) {
        return PROTECTIONS.get(subject);
    }

    private record Protection(AbilityResourceAccount account, LossPolicy policy, Consumer<Resolution> onAbsorbed,
                              BooleanSupplier active) {}
    private record Payment(Protection protection, Resolution resolution,
                           AbilityResourceAccount.@Nullable Debit debit) {}
}
