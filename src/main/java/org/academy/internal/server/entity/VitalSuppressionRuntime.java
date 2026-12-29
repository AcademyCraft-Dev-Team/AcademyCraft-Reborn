package org.academy.internal.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.entity.VitalSuppressionLease;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger;
import org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.program.ProgramDamage;
import org.academy.internal.common.authority.CallerAuthority;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.mixin.common.LivingHealthDataAccessor;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoublePredicate;
import java.util.function.Supplier;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class VitalSuppressionRuntime {
    private static final Map<LivingEntity, VitalSuppressionState> STATES = new IdentityHashMap<>();
    private static volatile boolean hasStates;
    private static final ThreadLocal<RawRead> RAW_READS = new ThreadLocal<>();
    private static final ThreadLocal<IdentityHashMap<LivingEntity, Submission>> SUBMISSIONS = new ThreadLocal<>();
    private static final ThreadLocal<IdentityHashMap<LivingEntity, Integer>> RECONCILING = new ThreadLocal<>();

    private VitalSuppressionRuntime() {}

    private enum WriteMode { COMMITTED, EXPECTED, ABYSS }

    public static VitalSuppressionLease acquire(LivingEntity subject, Identifier source, int durationTicks) {
        return acquireCommitted(subject, source, durationTicks, TrueHealthOffsetRuntime.effectiveHealth(subject));
    }

    public static VitalSuppressionLease acquireCommitted(LivingEntity subject, Identifier source,
                                                         int durationTicks, float committedHealth) {
        return acquire(subject, source, durationTicks, committedHealth, WriteMode.COMMITTED);
    }

    public static VitalSuppressionLease acquireExpected(LivingEntity subject, Identifier source,
                                                        int durationTicks, float remainingHealth) {
        return acquire(subject, source, durationTicks, remainingHealth, WriteMode.EXPECTED);
    }

    public static VitalSuppressionLease acquireAbyss(LivingEntity subject, Identifier source, float remainingHealth) {
        if (!CallerAuthority.after(VitalSuppressionRuntime.class, "acquireAbyss")
                .isOriginalClass(ProgramDamage.class)) return INACTIVE;
        return acquire(subject, source, VitalSuppressionService.UNTIL_RELEASED, remainingHealth, WriteMode.ABYSS);
    }

    private static VitalSuppressionLease acquire(LivingEntity subject, Identifier source,
                                                 int durationTicks, float committedHealth, WriteMode mode) {
        requireServer(subject);
        Objects.requireNonNull(source);
        requireDuration(durationTicks);
        if (!Float.isFinite(committedHealth) || committedHealth < 0) {
            throw new IllegalArgumentException("Invalid committed health");
        }
        boolean abyss = mode == WriteMode.ABYSS;
        if (ActorVectorReflection.protectedInstance(subject)
                || abyss && !Float.isNaN(VectorHealthLedger.protectedHealth(subject))) return INACTIVE;
        float current = abyss ? committedHealth : TrueHealthOffsetRuntime.effectiveHealth(subject);
        float health = Float.isFinite(current) ? Math.clamp(current, Math.min(0.0f, committedHealth), committedHealth) : committedHealth;
        VitalSuppressionState state;
        synchronized (STATES) {
            state = STATES.computeIfAbsent(subject, ignored -> new VitalSuppressionState());
            hasStates = true;
        }
        long token = state.acquire(source, health, now(subject), durationTicks);
        if (abyss || needsReconciliation(subject, health)) {
            var scopes = RECONCILING.get();
            if (scopes == null) { scopes = new IdentityHashMap<>(); RECONCILING.set(scopes); }
            scopes.merge(subject, 1, Integer::sum);
            try {
                if (abyss) {
                    HealthLossGuards.maintenance(subject, () -> VectorDeviation.Server.runWithHealthWriteLimitBypassed(
                            () -> EntityControlApi.forceSetTrueHealth(subject, health)));
                } else {
                    HealthLossGuards.maintenance(subject, () -> EntityControlApi.forceSetTrueHealth(subject, health));
                }
            } finally {
                int remaining = scopes.get(subject) - 1;
                if (remaining == 0) scopes.remove(subject); else scopes.put(subject, remaining);
                if (scopes.isEmpty()) RECONCILING.remove();
            }
            if (mode == WriteMode.COMMITTED && needsReconciliation(subject, health)) {
                state.release(source, token);
                AcademyCraft.LOGGER.warn("Vital suppression could not reconcile health storage for {}",
                        subject.getUUID());
            }
        }
        return new Lease(SuppressionSubject.of(state, subject), source, token, state);
    }

    private static boolean needsReconciliation(LivingEntity subject, float health) {
        float physical = EntityControlApi.getAuthoritativeHealth(subject);
        if (Float.isFinite(physical) && physical >= 0 && physical <= health + 0.05f) return false;
        // A Mixin may replace getHealth with a constant. Accept its projection only when both
        // actual vanilla storage and the direct reader agree; a no-op setter is insufficient.
        if (!EntityControlApi.describeTrueHealthLocator(subject).equals("vanilla")) return true;
        float stored = subject.getEntityData().get(LivingHealthDataAccessor.academy$healthAccessor());
        if (!Float.isFinite(stored) || stored < 0 || stored > health + 0.05f) return true;
        float visible = subject.getHealth();
        return !Float.isFinite(visible) || !(visible >= 0) || !(visible <= health + 0.05f);
    }

    public static float projectedHealth(LivingEntity subject, float observed) {
        if (subject == null || isRawRead(subject)) return Float.NaN;
        if (EntityExecutionService.isTerminal(subject)) return 0;
        var state = state(subject);
        if (state == null || !Float.isNaN(VectorHealthLedger.protectedHealth(subject))) return Float.NaN;
        float ceiling = state.ceiling(now(subject));
        if (!Float.isFinite(ceiling)) return Float.NaN;
        if (!Float.isFinite(observed)) return ceiling;
        // Compatibility getters may start from raw storage after the base getter applied its offset.
        float offsetHealth = TrueHealthOffsetRuntime.applyStoredOffset(subject, observed);
        return Math.clamp(offsetHealth, Math.min(0.0f, ceiling), ceiling);
    }

    public static boolean isRawRead(LivingEntity subject) {
        for (var read = RAW_READS.get(); read != null; read = read.parent()) {
            if (read.subject() == subject) return true;
        }
        return false;
    }

    public static <T> T rawRead(LivingEntity subject, Supplier<T> reader) {
        Objects.requireNonNull(subject);
        Objects.requireNonNull(reader);
        var parent = RAW_READS.get();
        if (parent != null && parent.subject() == subject) return reader.get();
        RAW_READS.set(new RawRead(subject, parent));
        try {
            return reader.get();
        } finally {
            if (parent == null) RAW_READS.remove();
            else RAW_READS.set(parent);
        }
    }

    public static float clampHealthWrite(LivingEntity subject, float requested) {
        if (EntityExecutionService.isTerminal(subject)) return 0;
        if (!Float.isNaN(VectorHealthLedger.protectedHealth(subject))) {
            return VectorHealthLedger.guardWrite(subject, requested);
        }
        var state = state(subject);
        if (state == null) return requested;
        float ceiling = state.ceiling(now(subject));
        if (!Float.isFinite(ceiling)) return requested;
        var submissions = SUBMISSIONS.get();
        var pending = submissions == null ? null : submissions.get(subject);
        if (pending != null) ceiling = Math.min(ceiling, pending.health);
        return Float.isFinite(requested) ? Math.clamp(requested, 0, ceiling) : ceiling;
    }

    public static boolean commitHealthWrite(LivingEntity subject, float requested, DoublePredicate writer) {
        Objects.requireNonNull(writer);
        var submissions = SUBMISSIONS.get();
        if (submissions == null) {
            submissions = new IdentityHashMap<>();
            SUBMISSIONS.set(submissions);
        }
        var outer = submissions.get(subject);
        if (outer != null) {
            float bounded = clampHealthWrite(subject, requested);
            boolean accepted = writer.test(bounded);
            if (accepted) outer.health = Math.min(outer.health, bounded);
            return accepted;
        }
        var submission = new Submission();
        submissions.put(subject, submission);
        boolean accepted = false;
        try {
            float bounded = clampHealthWrite(subject, requested);
            accepted = writer.test(bounded);
            if (accepted) submission.health = Math.min(submission.health, bounded);
            return accepted;
        } finally {
            submissions.remove(subject);
            if (submissions.isEmpty()) SUBMISSIONS.remove();
            if (accepted) recordCommittedHealth(subject, submission.health);
        }
    }

    public static void recordCommittedHealth(LivingEntity subject, float health) {
        if (!Float.isFinite(health) || health < 0
                || TrueDamageCompatibility.isHurtNotification(subject)) return;
        var pending = SUBMISSIONS.get();
        if (pending != null && pending.containsKey(subject)) {
            pending.get(subject).health = Math.min(pending.get(subject).health, health);
            return;
        }
        var reconciling = RECONCILING.get();
        if (reconciling == null || !reconciling.containsKey(subject)) {
            HealthDamageObservations.recordCommittedHealth(subject, health);
        }
        var state = state(subject);
        if (state != null && Float.isNaN(VectorHealthLedger.protectedHealth(subject))) {
            state.committed(health, now(subject));
        }
    }

    private static VitalSuppressionState state(LivingEntity subject) {
        if (!hasStates) return null;
        synchronized (STATES) { return STATES.get(subject); }
    }

    static VitalSuppressionState captureTransfer(LivingEntity subject) { return state(subject); }

    static void bindTransfer(LivingEntity previous, LivingEntity replacement, VitalSuppressionState state, long delta) {
        if (state == null) return;
        synchronized (STATES) {
            STATES.remove(previous, state);
            state.rebaseClock(delta);
            SuppressionSubject.rebind(state, replacement);
            STATES.put(replacement, state);
            hasStates = true;
        }
    }

    private static long now(LivingEntity subject) { return subject.level().getGameTime(); }

    private static final VitalSuppressionLease INACTIVE = new VitalSuppressionLease() {
        @Override public boolean isActive() { return false; }
        @Override public boolean refresh(int durationTicks) { return false; }
        @Override public void close() {}
    };

    private static void requireServer(LivingEntity subject) {
        Objects.requireNonNull(subject);
        if (!(subject.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            throw new IllegalStateException("Vital suppression requires the server thread");
        }
    }

    private static void requireDuration(int durationTicks) {
        if (durationTicks < 1 && durationTicks != VitalSuppressionService.UNTIL_RELEASED) {
            throw new IllegalArgumentException("Duration must be positive or source-owned");
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof LivingEntity living) {
            if (!EntityVitalTransferRuntime.retainLeaving(living)) clear(living);
        }
    }

    @SubscribeEvent
    public static void clonePlayer(PlayerEvent.Clone event) {
        if (!event.isWasDeath()) return;
        clear(event.getOriginal());
        clear(event.getEntity());
    }

    static void clear(LivingEntity subject) {
        synchronized (STATES) {
            STATES.remove(subject);
            hasStates = !STATES.isEmpty();
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        synchronized (STATES) {
            STATES.entrySet().removeIf(entry -> entry.getKey().level().getServer() == event.getServer()
                    && entry.getValue().prune(now(entry.getKey())));
            hasStates = !STATES.isEmpty();
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        synchronized (STATES) {
            STATES.keySet().removeIf(entity -> entity.level().getServer() == event.getServer());
            hasStates = !STATES.isEmpty();
        }
    }

    private record RawRead(LivingEntity subject, RawRead parent) {}

    private static final class Submission { float health = Float.POSITIVE_INFINITY; }

    private record Lease(SuppressionSubject owner, Identifier source, long token,
                         VitalSuppressionState state) implements VitalSuppressionLease {
        @Override public LivingEntity subject() { return (LivingEntity) owner.get(); }
        @Override public boolean isActive() {
            var entity = subject();
            return entity != null && VitalSuppressionRuntime.state(entity) == state
                    && state.active(source, token, now(entity));
        }

        @Override public boolean refresh(int durationTicks) {
            requireDuration(durationTicks);
            var entity = subject();
            if (entity == null || VitalSuppressionRuntime.state(entity) != state) return false;
            requireServer(entity);
            return state.refresh(source, token, now(entity), durationTicks);
        }

        @Override public void close() {
            var entity = subject();
            if (entity == null) return;
            requireServer(entity);
            state.release(source, token);
        }
    }
}
