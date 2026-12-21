package org.academy.api.server.damage;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.authority.CallerAuthority;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.internal.server.entity.CommittedDeathNotifications;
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
        var abyss = org.academy.internal.common.ability.program.ProgramDamage.reduceSkill(subject, source, intendedDamage);
        if (abyss.isPresent()) return abyss.get();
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
            if (existing.subject == subject && existing.source == source && !existing.intent.finishing) {
                intent = existing.intent;
                break;
            }
        }
        boolean ownsIntent = intent == null;
        if (ownsIntent) intent = new Intent(before, subject.getAbsorptionAmount(), intendedDamage,
                org.academy.internal.common.world.damagesource.DamageTypes.bypassesAbsorption(source),
                vectorProtected(subject));
        else if (!Float.isFinite(intent.damage) && Float.isFinite(intendedDamage)) intent.damage = intendedDamage;
        var observation = new Observation(subject, source, before, intent);
        scopes.push(observation);
        var stack = scopes;
        return () -> {
            if (ACTIVE.get() != stack || stack.peek() != observation) {
                throw new IllegalStateException("Health observations must close in stack order on their opening thread");
            }
            try {
                if (ownsIntent) {
                    commitIntendedDamage(subject, source);
                    if (observation.intent.lethal != null) {
                        observation.intent.lethal.ready = true;
                        org.academy.api.server.entity.EntityExecutionService.completeLethalDamage(observation.intent.lethal);
                    }
                    if (observation.intent.deferredDeath && observation.intent.deathCompleted
                            && !observation.intent.deathDeclared) {
                        observation.intent.deathDeclared = true;
                        CommittedDeathNotifications.post(subject, source);
                    }
                    completeObservation(subject, source, observation.intent);
                }
            } finally {
                stack.pop();
                if (stack.isEmpty()) ACTIVE.remove();
            }
        };
    }

    /** Queues output until the owning writer and any lethal settlement have returned. */
    public static boolean deferDamageCompletion(LivingEntity subject, DamageContainer completion, boolean notifyTaken) {
        var observation = observation(subject, completion.getSource());
        if (observation == null || observation.intent.finishing) return false;
        observation.intent.completion = completion;
        observation.intent.notifyTaken |= notifyTaken;
        return true;
    }

    public static void recordDamageLifecycle(LivingEntity subject, DamageSource source) {
        var observation = observation(subject, source);
        if (observation != null) observation.intent.lifecycleCompleted = true;
    }

    public static void recordDamageFeedback(LivingEntity subject, DamageSource source) {
        var observation = observation(subject, source);
        if (observation != null) observation.intent.feedbackCompleted = true;
    }

    public static boolean claimDamageFeedback(LivingEntity subject, DamageSource source) {
        var observation = observation(subject, source);
        if (observation == null) return true;
        if (observation.intent.feedbackCompleted) return false;
        observation.intent.feedbackCompleted = true;
        return true;
    }

    /** Ordinary hurt may reach die before its projected damage receipt is finalized. */
    public static boolean deferDeathNotification(LivingEntity subject, DamageSource source) {
        var observation = observation(subject, source);
        if (observation == null) return false;
        commitIntendedDamage(subject, source);
        boolean owned = source instanceof org.academy.api.common.damage.SkillDamageSource
                || org.academy.internal.common.world.damagesource.DamageTypes.isAcademyDamage(source);
        if (observation.intent.lethal == null && (!owned || !(observation.intent.beforeHealth > 0)
                || TrueHealthOffsetRuntime.effectiveHealth(subject) > 0)) return false;
        observation.intent.deferredDeath = true;
        return true;
    }

    public static void recordDeathDeclaration(LivingEntity subject, DamageSource source) {
        var observation = observation(subject, source);
        if (observation != null) observation.intent.deathDeclared = true;
    }

    public static boolean hasLethalDamageReceipt(LivingEntity subject) {
        var scopes = ACTIVE.get();
        if (scopes != null) for (var observation : scopes) {
            if (observation.subject == subject) {
                return observation.intent.lethal != null || observation.intent.deferredDeath;
            }
        }
        return false;
    }

    public static boolean claimSkillKillNotification(LivingEntity subject) {
        var scopes = ACTIVE.get();
        if (scopes != null) for (var observation : scopes) {
            if (observation.subject != subject) continue;
            var intent = observation.intent;
            if (!intent.deathCompleted || intent.skillKillDeclared) return false;
            intent.skillKillDeclared = true;
            return true;
        }
        return false;
    }

    private static void completeObservation(LivingEntity subject, DamageSource source, Intent intent) {
        float healthDamage = Math.max(0, intent.beforeHealth - intent.settledHealth);
        float absorptionDamage = Math.max(0, intent.beforeAbsorption - intent.settledAbsorption);
        if (intent.enforced && healthDamage > 0 && Float.isFinite(healthDamage)
                && (intent.lethal == null || intent.deathCompleted)) {
            if (!intent.lifecycleCompleted) {
                org.academy.internal.common.world.damagesource.SkillDamageUtil.completeProjectedDamage(
                        subject, source, intent.damage, healthDamage + absorptionDamage);
            } else {
                org.academy.internal.common.world.damagesource.SkillDamageUtil.completeDamageFeedback(
                        subject, source, intent.deathCompleted);
            }
        }
        var completion = intent.completion;
        if (completion == null) return;
        boolean owned = source instanceof org.academy.api.common.damage.SkillDamageSource
                || org.academy.internal.common.world.damagesource.DamageTypes.isAcademyDamage(source);
        if ((intent.enforced || owned && (healthDamage > 0 || absorptionDamage > 0))
                && Float.isFinite(healthDamage) && Float.isFinite(absorptionDamage)) {
            completion.setNewDamage(healthDamage + absorptionDamage);
            completion.captureInflictedDamage();
            completion.setNewDamage(healthDamage);
        }
        intent.finishing = true;
        org.academy.internal.common.world.damagesource.DamageCompletionDeclaration.complete(
                subject, completion, intent.notifyTaken);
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

    /** Records the amount the vector coordinator actually allowed to reach the damage writer. */
    public static void recordVectorAdmission(LivingEntity subject, DamageSource source, float admitted) {
        var observation = observation(subject, source);
        if (observation == null || !Float.isFinite(admitted) || admitted < 0
                || !CallerAuthority.after(HealthDamageObservations.class, "recordVectorAdmission")
                .isOriginalClass(VectorReflection.Server.class)) return;
        var intent = observation.intent;
        intent.vectorAdmission = Math.min(intent.vectorAdmission, admitted);
    }

    /** An undecided hit on a fully protected instance has no projection allowance. */
    public static float admittedDamage(LivingEntity subject, DamageSource source, float requested) {
        var observation = observation(subject, source);
        if (observation != null) {
            var intent = observation.intent;
            if (Float.isFinite(intent.vectorAdmission)) return Math.min(requested, intent.vectorAdmission);
            if (intent.vectorProtected) return 0;
        }
        return vectorProtected(subject) ? 0 : requested;
    }

    private static boolean vectorProtected(LivingEntity subject) {
        return org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection.protectedInstance(subject);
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
                || !level.getServer().isSameThread() || subject.isRemoved() || !(event.beforeHealth() > 0)
                || !(admittedDamage(subject, event.source(), event.damage()) >= event.damage())) return false;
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
        float damage = admittedDamage(subject, source, intent.damage);
        if (!intent.published && Float.isFinite(damage) && damage > 0 && intent.beforeHealth > 0) {
            intent.published = true;
            intent.damage = damage;
            var event = new LivingDamageIntentEvent(subject, source, intent.beforeHealth,
                    intent.beforeAbsorption, damage, intent.bypassAbsorption);
            intent.event = event;
            NeoForge.EVENT_BUS.post(event);
            intent.enforced = event.projectionApplied();
            intent.settledHealth = TrueHealthOffsetRuntime.effectiveHealth(subject);
            intent.settledAbsorption = subject.getAbsorptionAmount();
        }
        return intent.enforced ? TrueHealthOffsetRuntime.effectiveHealth(subject) : Float.NaN;
    }

    /** Only a sealed true-health writer can supply the post-guard ceiling, never a posted event. */
    public static boolean projectTrueHealthIntent(LivingEntity subject, DamageSource source, float remaining) {
        var observation = observation(subject, source);
        if (observation == null) return false;
        var intent = observation.intent;
        if (!intent.formulaFinal || !intent.bypassAbsorption || intent.published
                || !CallerAuthority.after(HealthDamageObservations.class, "projectTrueHealthIntent")
                .isOriginalClass(org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt.class)
                || !(remaining >= 0 && remaining < intent.beforeHealth)
                || remaining < intent.beforeHealth - admittedDamage(subject, source, intent.damage)) return false;

        // Give source-owned leases first refusal. They must remain independently releasable.
        commitIntendedDamage(subject, source);
        if (intent.enforced || intent.event == null || !(intent.damage > 0)
                || !TrueHealthOffsetRuntime.installIntent(subject, remaining)) return false;
        intent.event.markProjectionApplied();
        intent.enforced = true;
        intent.settledHealth = TrueHealthOffsetRuntime.effectiveHealth(subject);
        return true;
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
        float protectedHealth = org.academy.api.server.entity.VitalSuppressionService.protectedHealth(subject);
        if (!Float.isNaN(protectedHealth)) return protectedHealth;
        float effective = TrueHealthOffsetRuntime.effectiveHealth(subject);
        // A genuinely unbounded reader cannot be represented by a finite vanilla display mirror.
        if (effective == Float.POSITIVE_INFINITY) return effective;
        if (TrueHealthOffsetRuntime.overridesHealth(subject)
                || !"vanilla".equals(EntityControlApi.describeTrueHealthLocator(subject))) return effective;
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
            float observed = Float.isFinite(observation.intent.settledHealth)
                    ? observation.intent.settledHealth : TrueHealthOffsetRuntime.effectiveHealth(subject);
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
        final boolean vectorProtected;
        float vectorAdmission = Float.POSITIVE_INFINITY;
        float damage;
        float settledHealth = Float.NaN, settledAbsorption = Float.NaN;
        boolean bypassAbsorption, published, enforced, formulaFinal, deathCompleted;
        boolean lifecycleCompleted, feedbackCompleted, notifyTaken, finishing;
        boolean deferredDeath, deathDeclared, skillKillDeclared;
        DamageContainer completion;
        LivingDamageIntentEvent event;
        LethalReceipt lethal;
        Intent(float health, float absorption, float damage, boolean bypassAbsorption, boolean vectorProtected) {
            this.beforeHealth = health;
            this.beforeAbsorption = Float.isFinite(absorption) ? Math.max(0, absorption) : 0;
            this.damage = damage;
            this.bypassAbsorption = bypassAbsorption;
            this.vectorProtected = vectorProtected;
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
            if (level.getServer().getTickCount() != tick || target.level() != level
                    || (actor.level() != level && !org.academy.internal.common.ability.program.ProgramDamage
                            .permitsLethal(source, actor, target))
                    || target.isRemoved() || !target.getUUID().equals(targetId) || target.getId() != entityId
                    || level.getEntity(targetId) != target || level.getEntity(entityId) != target) return false;
            if (!(admittedDamage(target, source, intent.damage) >= intent.damage) || vectorProtected(target)) return false;
            float remaining = TrueHealthOffsetRuntime.effectiveHealth(target);
            return Float.isFinite(remaining) && remaining <= 0 && authorizationStillValid.getAsBoolean();
        }
    }
}
