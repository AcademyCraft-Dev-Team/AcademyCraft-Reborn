package org.academy.api.server.damage;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.academy.api.server.entity.VitalSuppressionService;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class HealthDamageObservations {
    private static final ThreadLocal<@Nullable ArrayDeque<Observation>> ACTIVE = new ThreadLocal<>();
    private static final ThreadLocal<Integer> ACADEMY_ATTACK_DEPTH = ThreadLocal.withInitial(() -> 0);

    private HealthDamageObservations() {}

    public static boolean isAcademyAttackActive() {
        Integer depth = ACADEMY_ATTACK_DEPTH.get();
        return depth != null && depth > 0;
    }

    /**
     * Used by {@code academy_hack} coremod to bypass third-party damage caps (such as {@code Math.min(amount, cap)})
     * strictly during an active Academy ability attack without accidentally inflating damage below the cap.
     */
    public static float bypassDamageCap(float a, float b, float incomingAmount) {
        if (isAcademyAttackActive() && Float.isFinite(incomingAmount) && incomingAmount > 0.0f) {
            if (Math.abs(a - incomingAmount) <= 1.0e-3f || Math.abs(b - incomingAmount) <= 1.0e-3f) {
                return incomingAmount;
            }
        }
        return Math.min(a, b);
    }

    public static double bypassDamageCap(double a, double b, double incomingAmount) {
        if (isAcademyAttackActive() && Double.isFinite(incomingAmount) && incomingAmount > 0.0) {
            if (Math.abs(a - incomingAmount) <= 1.0e-3 || Math.abs(b - incomingAmount) <= 1.0e-3) {
                return incomingAmount;
            }
        }
        return Math.min(a, b);
    }

    public static <T> T observe(LivingEntity subject, DamageSource source, Supplier<T> action) {
        try (var ignored = begin(subject, source)) {
            return ShieldSuppressionService.observeDamage(subject, source, action);
        }
    }

    public static <T> T observe(LivingEntity subject, DamageSource source, float intendedDamage, Supplier<T> action) {
        try (var ignored = begin(subject, source, intendedDamage)) {
            return ShieldSuppressionService.observeDamage(subject, source, action);
        }
    }

    public static boolean dispatch(LivingEntity subject, DamageSource source, float intendedDamage, BooleanSupplier action) {
        var reduced = provider().reduceSkill(subject, source, intendedDamage);
        if (reduced.isPresent()) return reduced.get();
        float before = healthBefore(subject);
        float beforeAbsorption = subject.getAbsorptionAmount();
        boolean academyAttack = source instanceof SkillDamageSource || provider().isAcademyDamage(source);
        if (academyAttack) {
            ACADEMY_ATTACK_DEPTH.set(ACADEMY_ATTACK_DEPTH.get() + 1);
        }
        try (var ignored = begin(subject, source, intendedDamage)) {
            boolean applied = ShieldSuppressionService.observeDamage(
                    subject, source, action::getAsBoolean);
            float enforced = commitIntendedDamage(subject, source);
            float absorbed = provider().bypassesAbsorption(source) ? 0.0f
                    : Math.max(0.0f, beforeAbsorption - subject.getAbsorptionAmount());
            boolean absorbedFully = absorbed > 0.05f && subject.getAbsorptionAmount() > 0.05f;
            float remainingForHealth = Math.max(0.0f, intendedDamage - absorbed);
            boolean settled = !absorbedFully && remainingForHealth > 0.05f
                    && provider().settleCustomStorageDamage(subject, source, before, remainingForHealth, applied);
            return applied || settled || Float.isFinite(enforced) && enforced < before;
        } finally {
            if (academyAttack) {
                int next = Math.max(0, ACADEMY_ATTACK_DEPTH.get() - 1);
                if (next == 0) ACADEMY_ATTACK_DEPTH.remove();
                else ACADEMY_ATTACK_DEPTH.set(next);
            }
        }
    }

    public static boolean settleDirectCustomStorage(LivingEntity subject, DamageSource source,
                                                    float beforeHealth, float resolvedDamage) {
        return provider().settleCustomStorageDamage(subject, source, beforeHealth, resolvedDamage, true);
    }

    public static Scope begin(LivingEntity subject, DamageSource source) {
        return begin(subject, source, Float.NaN);
    }

    public static Scope begin(LivingEntity subject, DamageSource source, float intendedDamage) {
        if (subject.level().isClientSide() || provider().isHurtNotification(subject)) return () -> {};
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
                provider().bypassesAbsorption(source),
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
                        EntityExecutionService.completeLethalDamage(observation.intent.lethal);
                    }
                    if (observation.intent.deferredDeath && observation.intent.deathCompleted
                            && !observation.intent.deathDeclared) {
                        observation.intent.deathDeclared = true;
                        provider().post(subject, source);
                    }
                    completeObservation(subject, source, observation.intent);
                }
            } finally {
                stack.pop();
                if (stack.isEmpty()) ACTIVE.remove();
            }
        };
    }

    public static void suppressSideEffects(LivingEntity subject, DamageSource source) {
        var observation = observation(subject, source);
        if (observation == null) return;
        observation.intent.suppressSideEffects = true;
        observation.intent.damage = 0;
        observation.intent.formulaFinal = true;
    }

    public static boolean suppressesSideEffects(LivingEntity subject, DamageSource source) {
        var observation = observation(subject, source);
        return observation != null && observation.intent.suppressSideEffects;
    }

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

    public static boolean deferDeathNotification(LivingEntity subject, DamageSource source) {
        var observation = observation(subject, source);
        if (observation == null) return false;
        commitIntendedDamage(subject, source);
        boolean owned = source instanceof SkillDamageSource
                || provider().isAcademyDamage(source);
        if (observation.intent.lethal == null && (!owned || !(observation.intent.beforeHealth > 0)
                || provider().effectiveHealth(subject) > 0)) return false;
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
                provider().completeProjectedDamage(
                        subject, source, intent.damage, healthDamage + absorptionDamage);
            } else {
                provider().completeDamageFeedback(
                        subject, source, intent.deathCompleted);
            }
        }
        var completion = intent.completion;
        if (completion == null) return;
        boolean owned = source instanceof SkillDamageSource
                || provider().isAcademyDamage(source);
        if ((intent.enforced || owned && (healthDamage > 0 || absorptionDamage > 0))
                && Float.isFinite(healthDamage) && Float.isFinite(absorptionDamage)) {
            if (completion.getReduction(DamageContainer.Reduction.ABSORPTION) != absorptionDamage) {
                completion.setReduction(DamageContainer.Reduction.ABSORPTION, absorptionDamage);
            }
            completion.setNewDamage(healthDamage);
        }
        intent.finishing = true;
        provider().complete(
                subject, completion, intent.notifyTaken);
    }

    public interface Scope extends AutoCloseable { @Override void close(); }

    public static void resolveIntendedDamage(LivingEntity subject, DamageSource source, float damage, boolean bypassAbsorption) {
        var observation = observation(subject, source);
        if (observation == null || !Float.isFinite(damage) || damage < 0
                || observation.intent.published || observation.intent.formulaFinal) return;
        observation.intent.damage = damage;
        observation.intent.bypassAbsorption = bypassAbsorption;
    }

    public static void freezeIntendedDamage(LivingEntity subject, DamageSource source, float damage, boolean bypassAbsorption) {
        var observation = observation(subject, source);
        if (observation == null || !Float.isFinite(damage) || damage < 0
                || observation.intent.published || observation.intent.formulaFinal) return;
        observation.intent.damage = damage;
        observation.intent.bypassAbsorption = bypassAbsorption;
        observation.intent.formulaFinal = true;
    }

    public static void recordVectorAdmission(LivingEntity subject, DamageSource source, float admitted) {
        var observation = observation(subject, source);
        if (observation == null || !Float.isFinite(admitted) || admitted < 0
                || !provider().admitsVector()) return;
        var intent = observation.intent;
        intent.vectorAdmission = Math.min(intent.vectorAdmission, admitted);
    }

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
        return provider().protectedInstance(subject);
    }

    public static boolean deferLethalCompletion(LivingDamageIntentEvent event, LivingEntity actor,
                                                ResourceLocation reason, BooleanSupplier authorizationStillValid) {
        var subject = event.getEntity();
        var observation = observation(subject, event.source());
        if (observation == null || observation.intent.event != event || !event.projectionApplied()
                || observation.intent.lethal != null || !(subject.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || subject.isRemoved() || !(event.beforeHealth() > 0)
                || !(admittedDamage(subject, event.source(), event.damage()) >= event.damage())) return false;
        float healthDamage = event.damage() - (event.bypassAbsorption() ? 0
                : Math.min(event.beforeAbsorption(), event.damage()));
        float remaining = provider().effectiveHealth(subject);
        if (!(healthDamage >= event.beforeHealth()) || !Float.isFinite(remaining) || remaining > 0) return false;
        observation.intent.lethal = new LethalReceipt(actor, subject, event.source(), reason, level,
                authorizationStillValid, observation.intent);
        return true;
    }

    public static void recordDeathCompleted(LivingEntity subject) {
        var scopes = ACTIVE.get();
        if (scopes == null || !provider().admitsCompletion()) return;
        for (var observation : scopes) {
            if (observation.subject == subject) {
                observation.intent.deathCompleted = true;
                return;
            }
        }
    }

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
            intent.settledHealth = provider().effectiveHealth(subject);
            intent.settledAbsorption = subject.getAbsorptionAmount();
        }
        return intent.enforced ? provider().effectiveHealth(subject) : Float.NaN;
    }

    public static boolean projectTrueHealthIntent(LivingEntity subject, DamageSource source, float remaining) {
        var observation = observation(subject, source);
        if (observation == null) return false;
        var intent = observation.intent;
        if (!intent.formulaFinal || !intent.bypassAbsorption || intent.published
                || !provider().admitsIntent()
                || !(remaining >= 0 && remaining < intent.beforeHealth)
                || remaining < intent.beforeHealth - admittedDamage(subject, source, intent.damage)) return false;

        commitIntendedDamage(subject, source);
        if (intent.enforced || intent.event == null || !(intent.damage > 0)
                || !provider().installIntent(subject, remaining)) return false;
        intent.event.markProjectionApplied();
        intent.enforced = true;
        intent.settledHealth = provider().effectiveHealth(subject);
        return true;
    }

    private static @Nullable Observation observation(LivingEntity subject, DamageSource source) {
        var scopes = ACTIVE.get();
        if (scopes != null) for (var observation : scopes) {
            if (observation.subject == subject) return observation.source == source ? observation : null;
        }
        return null;
    }

    public static void recordCommittedHealth(LivingEntity subject, float health) {
        if (!Float.isFinite(health) || health < 0 || provider().isHurtNotification(subject)) return;
        var scopes = ACTIVE.get();
        if (scopes == null) return;
        for (var observation : scopes) {
            if (observation.subject == subject) {
                observation.committed = Math.min(observation.committed, health);
                if (Float.isFinite(observation.before) && health < observation.notified) {
                    float previous = observation.notified;

                    observation.notified = health;
                    NeoForge.EVENT_BUS.post(new LivingHealthCommitEvent(subject, observation.source, previous, health));
                }
                return;
            }
        }
    }

    public static double guardPayment(LivingEntity subject, ResourceLocation guard) {
        var scopes = ACTIVE.get();
        if (scopes != null) for (var scope : scopes) {
            if (scope.subject != subject) continue;
            var paid = scope.intent.guardPayments;
            return paid == null ? 0 : paid.getOrDefault(guard, 0.0);
        }
        return 0;
    }

    public static void recordGuardPayment(LivingEntity subject, ResourceLocation guard, double cost) {
        if (!(cost > 0) || !Double.isFinite(cost)) return;
        var scopes = ACTIVE.get();
        if (scopes != null) for (var scope : scopes) {
            if (scope.subject != subject) continue;
            if (scope.intent.guardPayments == null) scope.intent.guardPayments = new HashMap<>();
            scope.intent.guardPayments.merge(guard, cost, Double::sum);
            return;
        }
    }

    public static @Nullable DamageSource currentSource(LivingEntity subject) {
        if (provider().isHurtNotification(subject)) return null;
        var scopes = ACTIVE.get();
        if (scopes != null) for (var observation : scopes) {
            if (observation.subject == subject) return observation.source;
        }
        return null;
    }

    private static float healthBefore(LivingEntity subject) {
        float protectedHealth = VitalSuppressionService.protectedHealth(subject);
        if (!Float.isNaN(protectedHealth)) return protectedHealth;
        float effective = provider().effectiveHealth(subject);

        if (effective == Float.POSITIVE_INFINITY) return effective;
        if (provider().overridesHealth(subject)
                || !"vanilla".equals(provider().describeTrueHealthLocator(subject))) return effective;
        float stored = subject.getEntityData().get(LivingEntity.DATA_HEALTH_ID);
        return Float.isFinite(stored) && stored >= 0 ? Math.min(effective, stored) : effective;
    }

    public static float committedDamageHealth(LivingEntity subject, DamageSource source) {
        if (provider().isHurtNotification(subject)) return Float.NaN;
        var scopes = ACTIVE.get();
        if (scopes == null) return Float.NaN;
        for (var observation : scopes) {
            if (observation.subject != subject) continue;
            if (observation.source != source) return Float.NaN;
            float observed = Float.isFinite(observation.intent.settledHealth)
                    ? observation.intent.settledHealth : provider().effectiveHealth(subject);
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
        boolean deferredDeath, deathDeclared, skillKillDeclared, suppressSideEffects;
        @Nullable DamageContainer completion;
        @Nullable LivingDamageIntentEvent event;
        @Nullable Map<ResourceLocation, Double> guardPayments;
        @Nullable LethalReceipt lethal;
        Intent(float health, float absorption, float damage, boolean bypassAbsorption, boolean vectorProtected) {
            this.beforeHealth = health;
            this.beforeAbsorption = Float.isFinite(absorption) ? Math.max(0, absorption) : 0;
            this.damage = damage;
            this.bypassAbsorption = bypassAbsorption;
            this.vectorProtected = vectorProtected;
        }
    }

    public static final class LethalReceipt {
        private final LivingEntity actor, target;
        private final DamageSource source;
        private final ResourceLocation reason;
        private final ServerLevel level;
        private final UUID targetId;
        private final int entityId, tick;
        private final BooleanSupplier authorizationStillValid;
        private final Intent intent;
        private boolean ready, claimed;

        private LethalReceipt(LivingEntity actor, LivingEntity target, DamageSource source, ResourceLocation reason,
                             ServerLevel level, BooleanSupplier authorizationStillValid, Intent intent) {
            this.actor = Objects.requireNonNull(actor);
            this.target = target;
            this.source = source;
            this.reason = Objects.requireNonNull(reason);
            this.level = level;
            this.targetId = target.getUUID();
            this.entityId = target.getId();
            this.tick = level.getServer().getTickCount();
            this.authorizationStillValid = Objects.requireNonNull(authorizationStillValid);
            this.intent = intent;
        }

        public LivingEntity actor() { return actor; }
        public LivingEntity target() { return target; }
        public DamageSource source() { return source; }
        public ResourceLocation reason() { return reason; }
        public boolean deathCompleted() { return ready && intent.deathCompleted; }

        public boolean claim() {
            if (!ready || claimed || !level.getServer().isSameThread()) return false;
            claimed = true;
            return stillValid();
        }

        public boolean stillValid() {
            if (!ready || !claimed || !level.getServer().isSameThread()) return false;
            if (level.getServer().getTickCount() != tick || target.level() != level
                    || (actor.level() != level && !provider().permitsLethal(source, actor, target))
                    || target.isRemoved() || !target.getUUID().equals(targetId) || target.getId() != entityId
                    || level.getEntity(targetId) != target || level.getEntity(entityId) != target) return false;
            if (!(admittedDamage(target, source, intent.damage) >= intent.damage) || vectorProtected(target)) return false;
            float remaining = provider().effectiveHealth(target);
            return Float.isFinite(remaining) && remaining <= 0 && authorizationStillValid.getAsBoolean();
        }
    }

    public interface Provider {
        default Optional<Boolean> reduceSkill(LivingEntity subject, DamageSource source, float amount) {
            return Optional.empty();
        }

        default boolean settleCustomStorageDamage(LivingEntity subject, DamageSource source,
                                                  float beforeHealth, float intendedDamage, boolean hurtApplied) {
            return false;
        }

        boolean bypassesAbsorption(DamageSource source);
        boolean isAcademyDamage(DamageSource source);
        void post(LivingEntity target, DamageSource source);
        void completeProjectedDamage(LivingEntity subject, DamageSource source, float damage, float total);
        void completeDamageFeedback(LivingEntity subject, DamageSource source, boolean died);
        void complete(LivingEntity subject, DamageContainer completion, boolean notifyTaken);
        boolean protectedInstance(LivingEntity subject);
        boolean permitsLethal(DamageSource source, LivingEntity actor, LivingEntity target);
        float effectiveHealth(LivingEntity subject);
        boolean installIntent(LivingEntity subject, float remaining);
        boolean overridesHealth(LivingEntity subject);
        boolean isHurtNotification(LivingEntity subject);
        String describeTrueHealthLocator(LivingEntity subject);
        boolean admitsVector();
        boolean admitsCompletion();
        boolean admitsIntent();
    }

    private static volatile @Nullable Provider provider;

    private static Provider provider() {
        return Objects.requireNonNull(provider, "HealthDamageObservations has not been initialized");
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("Damage observations already initialized");
        provider = Objects.requireNonNull(implementation);
    }
}
