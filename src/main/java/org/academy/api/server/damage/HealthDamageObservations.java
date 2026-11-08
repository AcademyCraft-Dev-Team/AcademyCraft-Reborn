package org.academy.api.server.damage;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.mixin.common.LivingHealthDataAccessor;

import java.util.ArrayDeque;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Synchronous receipts for accepted health loss, including custom getter/setter adapters. */
public final class HealthDamageObservations {
    private static final ThreadLocal<ArrayDeque<Observation>> ACTIVE = new ThreadLocal<>();

    private HealthDamageObservations() {}

    /** Wrap the entire damage settlement, including its completion event. Always unwinds on failure. */
    public static <T> T observe(LivingEntity subject, DamageSource source, Supplier<T> action) {
        try (var ignored = begin(subject, source)) {
            return org.academy.api.server.entity.ShieldSuppressionService.observeDamage(subject, source, action);
        }
    }

    public static <T> T observe(LivingEntity subject, DamageSource source, float intendedDamage, Supplier<T> action) {
        try (var ignored = begin(subject, source, intendedDamage)) {
            return org.academy.api.server.entity.ShieldSuppressionService.observeDamage(subject, source, action);
        }
    }

    /** Observes an owned call site even when a target override never enters the base hurt method. */
    public static boolean dispatch(LivingEntity subject, DamageSource source, float intendedDamage, BooleanSupplier action) {
        float before = healthBefore(subject);
        try (var ignored = begin(subject, source, intendedDamage)) {
            boolean applied = org.academy.api.server.entity.ShieldSuppressionService.observeDamage(
                    subject, source, action::getAsBoolean);
            float enforced = commitIntendedDamage(subject, source);
            return applied || Float.isFinite(enforced) && enforced < before;
        }
    }

    /** Lexical, server-thread scope for trusted writers which must preserve their direct call stack. */
    public static Scope begin(LivingEntity subject, DamageSource source) {
        return begin(subject, source, Float.NaN);
    }

    public static Scope begin(LivingEntity subject, DamageSource source, float intendedDamage) {
        if (subject.level().isClientSide() || TrueDamageCompatibility.isHurtNotification(subject)) return () -> {};
        float before = healthBefore(subject);
        var scopes = ACTIVE.get();
        if (scopes == null) {
            scopes = new ArrayDeque<>();
            ACTIVE.set(scopes);
        }
        Intent intent = null;
        for (var existing : scopes) {
            if (existing.subject == subject && existing.source == source) { intent = existing.intent; break; }
        }
        boolean ownsIntent = intent == null;
        if (ownsIntent) intent = new Intent(before, subject.getAbsorptionAmount(), intendedDamage,
                org.academy.internal.common.world.damagesource.DamageTypes.bypassesAbsorption(source));
        else if (!Float.isFinite(intent.damage) && Float.isFinite(intendedDamage)) intent.damage = intendedDamage;
        var observation = new Observation(subject, source, before, intent);
        scopes.push(observation);
        var stack = scopes;
        return () -> {
            if (ACTIVE.get() != stack || stack.peek() != observation) {
                throw new IllegalStateException("Health observations must close in stack order on their opening thread");
            }
            try {
                if (ownsIntent) commitIntendedDamage(subject, source);
            } finally {
                stack.pop();
                if (stack.isEmpty()) ACTIVE.remove();
                if (ownsIntent && observation.intent.lethal != null) {
                    observation.intent.lethal.ready = true;
                    org.academy.api.server.entity.EntityExecutionService.completeLethalDamage(observation.intent.lethal);
                }
            }
        };
    }

    public interface Scope extends AutoCloseable { @Override void close(); }

    /** Refines the hit's input amount after its formula/mitigation calculation, before absorption. */
    public static void resolveIntendedDamage(LivingEntity subject, DamageSource source, float damage, boolean bypassAbsorption) {
        var observation = observation(subject, source);
        if (observation == null || !Float.isFinite(damage) || damage < 0
                || observation.intent.published || observation.intent.formulaFinal) return;
        observation.intent.damage = damage;
        observation.intent.bypassAbsorption = bypassAbsorption;
    }

    /** Seals a trusted, completed damage formula before dispatch through overridable target code. */
    public static void freezeIntendedDamage(LivingEntity subject, DamageSource source, float damage, boolean bypassAbsorption) {
        var observation = observation(subject, source);
        if (observation == null || !Float.isFinite(damage) || damage < 0
                || observation.intent.published || observation.intent.formulaFinal) return;
        observation.intent.damage = damage;
        observation.intent.bypassAbsorption = bypassAbsorption;
        observation.intent.formulaFinal = true;
    }

    /**
     * Defers a source-authorized lethal projection until the original damage stack has completed.
     * A manually posted event has no active receipt and cannot authorize this operation.
     */
    public static boolean deferLethalCompletion(LivingDamageIntentEvent event, LivingEntity actor,
                                                Identifier reason, BooleanSupplier authorizationStillValid) {
        var subject = event.getEntity();
        var observation = observation(subject, event.source());
        if (observation == null || observation.intent.event != event || !event.projectionApplied()
                || observation.intent.lethal != null || !(subject.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || subject.isRemoved() || !(event.beforeHealth() > 0)) return false;
        float healthDamage = event.damage() - (event.bypassAbsorption() ? 0
                : Math.min(event.beforeAbsorption(), event.damage()));
        float remaining = TrueHealthOffsetRuntime.effectiveHealth(subject);
        if (!(healthDamage >= event.beforeHealth()) || !Float.isFinite(remaining) || remaining > 0) return false;
        observation.intent.lethal = new LethalReceipt(actor, subject, event.source(), reason, level,
                authorizationStillValid, observation.intent);
        return true;
    }

    /** Captures vanilla completion before an overriding die method can rewrite the dead flag. */
    public static void recordDeathCompleted(LivingEntity subject) {
        var scopes = ACTIVE.get();
        if (scopes == null || !org.academy.internal.common.authority.CallerAuthority
                .after(HealthDamageObservations.class, "recordDeathCompleted").isAcademy()) return;
        if (scopes != null) for (var observation : scopes) {
            if (observation.subject == subject) {
                observation.intent.deathCompleted = true;
                return;
            }
        }
    }

    /** Settles an intent once. Trusted writers call this before feedback/death; lexical close is the fallback. */
    public static float commitIntendedDamage(LivingEntity subject, DamageSource source) {
        var observation = observation(subject, source);
        if (observation == null) return Float.NaN;
        var intent = observation.intent;
        if (!intent.published && Float.isFinite(intent.damage) && intent.damage > 0
                && Float.isFinite(intent.beforeHealth) && intent.beforeHealth > 0) {
            intent.published = true;
            var event = new LivingDamageIntentEvent(subject, source, intent.beforeHealth,
                    intent.beforeAbsorption, intent.damage, intent.bypassAbsorption);
            intent.event = event;
            NeoForge.EVENT_BUS.post(event);
            intent.enforced = event.projectionApplied();
        }
        return intent.enforced ? TrueHealthOffsetRuntime.effectiveHealth(subject) : Float.NaN;
    }

    private static Observation observation(LivingEntity subject, DamageSource source) {
        var scopes = ACTIVE.get();
        if (scopes != null) for (var observation : scopes) {
            if (observation.subject == subject) return observation.source == source ? observation : null;
        }
        return null;
    }

    /** Called only after a health writer accepts its final, post-protection value. */
    public static void recordCommittedHealth(LivingEntity subject, float health) {
        if (!Float.isFinite(health) || health < 0 || TrueDamageCompatibility.isHurtNotification(subject)) return;
        var scopes = ACTIVE.get();
        if (scopes == null) return;
        for (var observation : scopes) {
            if (observation.subject == subject) {
                observation.committed = Math.min(observation.committed, health);
                if (Float.isFinite(observation.before) && health < observation.notified) {
                    float previous = observation.notified;
                    // Set before dispatch: a listener may reconcile storage and report the same write again.
                    observation.notified = health;
                    NeoForge.EVENT_BUS.post(new LivingHealthCommitEvent(subject, observation.source, previous, health));
                }
                return;
            }
        }
    }

    /** Source of the innermost active damage settlement; null outside a real damage scope. */
    public static DamageSource currentSource(LivingEntity subject) {
        if (TrueDamageCompatibility.isHurtNotification(subject)) return null;
        var scopes = ACTIVE.get();
        if (scopes != null) for (var observation : scopes) {
            if (observation.subject == subject) return observation.source;
        }
        return null;
    }

    private static float healthBefore(LivingEntity subject) {
        float effective = TrueHealthOffsetRuntime.effectiveHealth(subject);
        if (!"vanilla".equals(EntityControlApi.describeTrueHealthLocator(subject))) return effective;
        float stored = subject.getEntityData().get(LivingHealthDataAccessor.academy$healthAccessor());
        return Float.isFinite(stored) && stored >= 0 ? Math.min(effective, stored) : effective;
    }

    /**
     * Returns the accepted remaining health, or NaN for cancelled, fully absorbed or unobserved hits.
     * The event's declared damage is deliberately insufficient evidence of an accepted health loss.
     */
    public static float committedDamageHealth(LivingEntity subject, DamageSource source) {
        if (TrueDamageCompatibility.isHurtNotification(subject)) return Float.NaN;
        var scopes = ACTIVE.get();
        if (scopes == null) return Float.NaN;
        for (var observation : scopes) {
            if (observation.subject != subject) continue;
            if (observation.source != source) return Float.NaN;
            float observed = TrueHealthOffsetRuntime.effectiveHealth(subject);
            float committed = Float.isFinite(observed) ? Math.min(observation.committed, observed) : observation.committed;
            return Float.isFinite(observation.before) && Float.isFinite(committed)
                    && committed >= 0 && committed < observation.before ? committed : Float.NaN;
        }
        return Float.NaN;
    }

    private static final class Observation {
        final LivingEntity subject;
        final DamageSource source;
        final float before;
        float committed = Float.POSITIVE_INFINITY;
        float notified;
        final Intent intent;

        Observation(LivingEntity subject, DamageSource source, float before, Intent intent) {
            this.subject = subject;
            this.source = source;
            this.before = before;
            this.notified = before;
            this.intent = intent;
        }
    }

    private static final class Intent {
        final float beforeHealth, beforeAbsorption;
        float damage;
        boolean bypassAbsorption, published, enforced, formulaFinal, deathCompleted;
        LivingDamageIntentEvent event;
        LethalReceipt lethal;
        Intent(float health, float absorption, float damage, boolean bypassAbsorption) {
            this.beforeHealth = health;
            this.beforeAbsorption = Float.isFinite(absorption) ? Math.max(0, absorption) : 0;
            this.damage = damage;
            this.bypassAbsorption = bypassAbsorption;
        }
    }

    /** Unforgeable through the public API: one completed hit, one target instance, one server tick. */
    public static final class LethalReceipt {
        private final LivingEntity actor, target;
        private final DamageSource source;
        private final Identifier reason;
        private final ServerLevel level;
        private final UUID targetId;
        private final int entityId, tick;
        private final BooleanSupplier authorizationStillValid;
        private final Intent intent;
        private boolean ready, claimed;

        private LethalReceipt(LivingEntity actor, LivingEntity target, DamageSource source, Identifier reason,
                             ServerLevel level, BooleanSupplier authorizationStillValid, Intent intent) {
            this.actor = java.util.Objects.requireNonNull(actor);
            this.target = target;
            this.source = source;
            this.reason = java.util.Objects.requireNonNull(reason);
            this.level = level;
            this.targetId = target.getUUID();
            this.entityId = target.getId();
            this.tick = level.getServer().getTickCount();
            this.authorizationStillValid = java.util.Objects.requireNonNull(authorizationStillValid);
            this.intent = intent;
        }

        public LivingEntity actor() { return actor; }
        public LivingEntity target() { return target; }
        public DamageSource source() { return source; }
        public Identifier reason() { return reason; }
        public boolean deathCompleted() { return ready && intent.deathCompleted; }

        /** Consumed only after the owning damage scope closes; stale or replaced entities are rejected. */
        public boolean claim() {
            if (!ready || claimed || !level.getServer().isSameThread()) return false;
            claimed = true;
            return stillValid();
        }

        /** Rechecked after optional provider preparation and immediately before terminal settlement. */
        public boolean stillValid() {
            if (!ready || !claimed || !level.getServer().isSameThread()) return false;
            if (level.getServer().getTickCount() != tick || target.level() != level || actor.level() != level
                    || target.isRemoved() || !target.getUUID().equals(targetId) || target.getId() != entityId
                    || level.getEntity(targetId) != target || level.getEntity(entityId) != target) return false;
            float remaining = TrueHealthOffsetRuntime.effectiveHealth(target);
            return Float.isFinite(remaining) && remaining <= 0 && authorizationStillValid.getAsBoolean();
        }
    }
}
