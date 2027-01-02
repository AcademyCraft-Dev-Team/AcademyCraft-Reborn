package org.academy.internal.server.entity;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.damage.ShieldDamageCommitEvent;
import org.academy.api.server.damage.ShieldDamageIntentEvent;
import org.academy.api.server.entity.*;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.Nullable;
import java.util.*;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;

@EventBusSubscriber
public final class ShieldSuppressionRuntime {
    private static final @Nullable Class<?> LEGACY_THREAD_DEATH =
            Class.forName(Error.class.getModule(), "java.lang.ThreadDeath");
    private static final Map<Entity, Map<ResourceLocation, VitalSuppressionState>> STATES = new IdentityHashMap<>();
    private static final Map<ResourceLocation, ShieldPoolAdapter> POOLS = new LinkedHashMap<>();
    private static final Map<ShieldPoolAdapter, ResourceLocation> IDS = new IdentityHashMap<>();
    private static final ShieldSuppressionLease INACTIVE = new ShieldSuppressionLease() {
        public boolean isActive() {
            return false;
        }

        public boolean refresh(int durationTicks) {
            requireDuration(durationTicks);
            return false;
        }

        public void close() {
        }
    };
    private static final ThreadLocal<@Nullable IdentityHashMap<Entity, Integer>> RAW = new ThreadLocal<>();
    private static final ThreadLocal<@Nullable IdentityHashMap<Entity, Integer>> RECONCILING = new ThreadLocal<>();
    private static final ThreadLocal<@Nullable Set<LivingEntity>> WRITING = new ThreadLocal<>();
    private static final ThreadLocal<@Nullable ArrayDeque<Observation>> OBSERVATIONS = new ThreadLocal<>();
    private static volatile List<RegisteredPool> poolSnapshot = List.of();
    private static volatile Set<ShieldPoolAdapter> disabled = Set.of();

    static {
        register(AnalyzedShieldPools.ADAPTER);
        register(new ShieldPoolAdapter() {
            public ResourceLocation id() {
                return ShieldSuppressionService.ABSORPTION;
            }

            public boolean supports(Entity subject) {
                return subject instanceof LivingEntity;
            }

            public float current(Entity subject) {
                return absorption((LivingEntity) subject);
            }

            public void writeCurrent(Entity subject, float amount) {
                ((LivingEntity) subject).setAbsorptionAmount(amount);
            }

            public void setCeiling(Entity subject, float ceiling) {
            }
        });
    }

    private ShieldSuppressionRuntime() {
    }

    public static synchronized void register(ShieldPoolAdapter adapter) {
        Objects.requireNonNull(adapter);
        var id = provider(adapter, () -> Objects.requireNonNull(adapter.id()), null);
        if (id == null) return;
        var existing = POOLS.putIfAbsent(id, adapter);
        if (existing != null && existing != adapter)
            throw new IllegalArgumentException("Duplicate shield pool " + id);
        IDS.put(adapter, id);
        if (existing == null) {
            poolSnapshot = POOLS.entrySet().stream()
                    .map(entry -> new RegisteredPool(entry.getKey(), entry.getValue()))
                    .toList();
        }
    }

    private static synchronized ShieldPoolAdapter pool(ResourceLocation id) {
        var pool = POOLS.get(id);
        if (pool == null) throw new IllegalArgumentException("Unknown shield pool " + id);
        return pool;
    }

    private static synchronized ResourceLocation id(ShieldPoolAdapter adapter) {
        return IDS.get(adapter);
    }

    private static boolean enabled(ShieldPoolAdapter adapter) {
        return !disabled.contains(adapter);
    }

    @Contract("_, _, !null -> !null")
    private static <T> @Nullable T provider(ShieldPoolAdapter adapter, Supplier<T> call, @Nullable T fallback) {
        if (!enabled(adapter)) return fallback;
        try {
            return call.get();
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError fatal) throw fatal;
            if (failure instanceof Error fatal && LEGACY_THREAD_DEATH != null && LEGACY_THREAD_DEATH.isInstance(fatal))
                throw fatal;
            synchronized (ShieldSuppressionRuntime.class) {
                if (enabled(adapter)) {
                    var updated = Collections.newSetFromMap(new IdentityHashMap<ShieldPoolAdapter, Boolean>());
                    updated.addAll(disabled);
                    updated.add(adapter);
                    disabled = Collections.unmodifiableSet(updated);
                    AcademyCraft.LOGGER.warn("Disabled failing shield adapter {} ({})",
                            IDS.get(adapter), adapter.getClass().getName(), failure);
                }
            }
            return fallback;
        }
    }

    private static boolean supports(ShieldPoolAdapter adapter, Entity subject) {
        return provider(adapter, () -> adapter.supports(subject), false);
    }

    private static float current(ShieldPoolAdapter adapter, Entity subject) {
        return provider(adapter, () -> rawRead(subject, () -> adapter.current(subject)), Float.NaN);
    }

    private static boolean ceiling(ShieldPoolAdapter adapter, Entity subject, float ceiling) {
        return provider(adapter, () -> reconciling(subject, () -> {
            adapter.setCeiling(subject, ceiling);
            return true;
        }), false);
    }

    private static void write(ShieldPoolAdapter adapter, Entity subject, float amount) {
        provider(adapter, () -> reconciling(subject, () -> {
            adapter.writeCurrent(subject, amount);
            recordCommitted(subject, id(adapter), current(adapter, subject));
            return true;
        }), false);
    }

    public static float absorption(LivingEntity subject) {
        return subject instanceof Player ? subject.getEntityData().get(Player.DATA_PLAYER_ABSORPTION_ID)
                : subject.absorptionAmount;
    }

    public static ShieldSuppressionLease acquireCommitted(Entity target, ResourceLocation source, int duration,
                                                          ResourceLocation poolId, float remaining) {
        return acquire(target, source, duration, poolId, remaining, true);
    }

    public static ShieldSuppressionLease acquireExpected(Entity target, ResourceLocation source, int duration,
                                                         ResourceLocation poolId, float remaining) {
        return acquire(target, source, duration, poolId, remaining, false);
    }

    private static ShieldSuppressionLease acquire(Entity target, ResourceLocation source, int duration,
                                                  ResourceLocation poolId, float remaining, boolean requirePhysicalWrite) {
        var adapter = pool(poolId);
        requireServer(target);
        Objects.requireNonNull(source);
        requireDuration(duration);
        if (!valid(remaining)) throw new IllegalArgumentException("Invalid shield receipt");
        var subject = provider(adapter, () -> adapter.canonicalSubject(target), null);
        if (subject == null || !supports(adapter, subject)) return INACTIVE;
        float actual = current(adapter, subject);
        if (!valid(actual)) return INACTIVE;
        float ceiling = Math.min(actual, remaining);
        VitalSuppressionState state;
        synchronized (STATES) {
            state = STATES.computeIfAbsent(subject, ignored -> new HashMap<>())
                    .computeIfAbsent(poolId, ignored -> new VitalSuppressionState());
        }
        long token = state.acquire(source, ceiling, now(subject), duration);
        return reconciling(subject, () -> {
            if (!ceiling(adapter, subject, state.ceiling(now(subject)))) {
                state.release(source, token);
                return INACTIVE;
            }
            if (actual > ceiling) write(adapter, subject, ceiling);
            float written = current(adapter, subject);
            recordCommitted(subject, poolId, written);
            if (requirePhysicalWrite && (!valid(written) || written > ceiling + .001f)) state.release(source, token);
            ceiling(adapter, subject, state.ceiling(now(subject)));
            return new Lease(SuppressionSubject.of(state, subject), source, token, poolId, state);
        });
    }

    public static List<ShieldPoolSnapshot> snapshot(Entity target) {
        var result = new ArrayList<ShieldPoolSnapshot>();
        for (var pool : poolSnapshot) {
            var adapter = pool.adapter();
            if (!supports(adapter, target)) continue;
            var subject = provider(adapter, () -> adapter.canonicalSubject(target), null);
            if (subject == null) continue;
            float stored = current(adapter, subject);
            if (!valid(stored)) continue;
            var id = pool.id();
            float projected = projected(subject, id, stored);
            float amount = Float.isFinite(projected) ? projected : stored;
            if (amount > 0) result.add(new ShieldPoolSnapshot(subject, id, amount));
        }
        return List.copyOf(result);
    }

    public static void declareDamage(Entity target, ResourceLocation poolId, @Nullable DamageSource source, float damage) {
        if (!Float.isFinite(damage) || damage <= 0 || source == null || target.level().isClientSide()
                || isHurtNotification(target)) return;
        requireServer(target);
        var adapter = pool(poolId);
        if (!supports(adapter, target)) return;
        var subject = provider(adapter, () -> adapter.canonicalSubject(target), null);
        if (subject == null || isHurtNotification(subject)) return;
        float stored = current(adapter, subject);
        if (!valid(stored)) return;
        float projected = projected(subject, poolId, stored);
        float before = Float.isFinite(projected) ? projected : stored;
        declareDamage(subject, poolId, source, before, damage);
    }

    public static void declareDamage(Entity target, ResourceLocation poolId, @Nullable DamageSource source, float before, float damage) {
        if (!valid(before) || before <= 0 || !Float.isFinite(damage) || damage <= 0 || source == null
                || target.level().isClientSide() || isReconciling(target) || isHurtNotification(target)) return;
        requireServer(target);
        var adapter = pool(poolId);
        if (!supports(adapter, target)) return;
        var subject = provider(adapter, () -> adapter.canonicalSubject(target), null);
        if (subject != null && !isReconciling(subject) && !isHurtNotification(subject))
            NeoForge.EVENT_BUS.post(new ShieldDamageIntentEvent(subject, poolId, source, before, damage));
    }

    public static ShieldSuppressionService.Scope beginExpectedDamage(Entity target, DamageSource source,
                                                                     ResourceLocation poolId, float damage) {
        if (target.level().isClientSide() || isReconciling(target) || isHurtNotification(target)) return () -> {
        };
        var before = snapshot(target).stream().filter(pool -> pool.pool().equals(poolId)).findFirst().orElse(null);
        if (before != null && (isReconciling(before.subject()) || isHurtNotification(before.subject()))) return () -> {
        };
        var observed = beginDamage(target, source);
        return new ShieldSuppressionService.Scope() {
            private boolean closed;

            public void close() {
                if (closed) return;
                closed = true;
                try {
                    observed.close();
                } finally {
                    if (before != null) declareDamage(before.subject(), poolId, source, before.amount(), damage);
                }
            }
        };
    }

    public static float projected(@Nullable Entity subject, ResourceLocation pool, float observed) {
        if (subject == null || isRawRead(subject)) return Float.NaN;
        var state = state(subject, pool);
        if (state == null || !enabled(pool(pool))) return Float.NaN;
        float ceiling = state.ceiling(now(subject));
        return Float.isFinite(ceiling) ? Float.isFinite(observed) ? Math.clamp(observed, 0, ceiling) : ceiling : Float.NaN;
    }

    public static boolean isRawRead(Entity subject) {
        var values = RAW.get();
        return values != null && values.containsKey(subject);
    }

    private static boolean isReconciling(Entity subject) {
        var values = RECONCILING.get();
        return values != null && values.containsKey(subject);
    }

    private static boolean isHurtNotification(Entity subject) {
        return subject instanceof LivingEntity living && TrueDamageCompatibility.isHurtNotification(living);
    }

    private static <T> T reconciling(Entity subject, Supplier<T> action) {
        var values = RECONCILING.get();
        if (values == null) {
            values = new IdentityHashMap<>();
            RECONCILING.set(values);
        }
        values.merge(subject, 1, Integer::sum);
        try {
            return action.get();
        } finally {
            int remaining = values.get(subject) - 1;
            if (remaining == 0) values.remove(subject);
            else values.put(subject, remaining);
            if (values.isEmpty()) RECONCILING.remove();
        }
    }

    public static <T> T rawRead(Entity subject, Supplier<T> reader) {
        var values = RAW.get();
        if (values == null) {
            values = new IdentityHashMap<>();
            RAW.set(values);
        }
        values.merge(subject, 1, Integer::sum);
        try {
            return reader.get();
        } finally {
            int remaining = values.get(subject) - 1;
            if (remaining == 0) values.remove(subject);
            else values.put(subject, remaining);
            if (values.isEmpty()) RAW.remove();
        }
    }

    public static void writeAbsorption(LivingEntity subject, float requested, DoubleConsumer writer) {
        if (subject.level().isClientSide() || TrueDamageCompatibility.isHurtNotification(subject)) {
            writer.accept(requested);
            return;
        }
        var writing = WRITING.get();
        if (writing == null) {
            writing = Collections.newSetFromMap(new IdentityHashMap<>());
            WRITING.set(writing);
        }
        if (!writing.add(subject)) {
            writer.accept(ShieldSuppressionService.clampAbsorptionWrite(subject, requested));
            return;
        }
        float before = absorption(subject);
        try {
            writer.accept(ShieldSuppressionService.clampAbsorptionWrite(subject, requested));
        } finally {
            writing.remove(subject);
            if (writing.isEmpty()) WRITING.remove();
            float accepted = absorption(subject);
            recordCommitted(subject, ShieldSuppressionService.ABSORPTION, accepted);
            notifyLoss(subject, ShieldSuppressionService.ABSORPTION, before, accepted,
                    HealthDamageObservations.currentSource(subject));
        }
    }

    public static void recordCommitted(Entity subject, ResourceLocation pool, float accepted) {
        if (!valid(accepted) || subject instanceof LivingEntity living && TrueDamageCompatibility.isHurtNotification(living))
            return;
        if (isReconciling(subject)) reconcileObservations(subject, pool, accepted);
        var state = state(subject, pool);
        if (state != null) {
            state.committed(accepted, now(subject));
            var adapter = pool(pool);
            if (!isReconciling(subject) && supports(adapter, subject))
                ceiling(adapter, subject, state.ceiling(now(subject)));
        }
    }

    public static <T> T observeDamage(Entity target, DamageSource source, Supplier<T> action) {
        try (var ignored = beginDamage(target, source)) {
            return action.get();
        }
    }

    public static ShieldSuppressionService.Scope beginDamage(Entity target, DamageSource source) {
        if (target.level().isClientSide() || isReconciling(target) || isHurtNotification(target))
            return () -> {
            };
        var observations = OBSERVATIONS.get();
        if (observations == null) {
            observations = new ArrayDeque<>();
            OBSERVATIONS.set(observations);
        }
        var captured = new ArrayList<Observation>();
        try {
            for (var pool : poolSnapshot) {
                var adapter = pool.adapter();
                if (!supports(adapter, target)) continue;
                var subject = provider(adapter, () -> adapter.canonicalSubject(target), null);
                if (subject == null || isReconciling(subject) || isHurtNotification(subject)) continue;
                float before = current(adapter, subject);
                if (!valid(before)) continue;
                var observation = new Observation(subject, pool, source, before);
                captured.add(observation);
                observations.push(observation);
            }
            return new DamageScope(observations, captured);
        } catch (RuntimeException | Error failure) {
            for (var observation : captured) observations.remove(observation);
            if (observations.isEmpty()) OBSERVATIONS.remove();
            throw failure;
        }
    }

    private static void notifyLoss(Entity subject, ResourceLocation pool, float before, float remaining, @Nullable DamageSource source) {
        if (!valid(before) || !valid(remaining) || remaining >= before) return;
        if (isReconciling(subject)) {
            reconcileObservations(subject, pool, remaining);
            return;
        }
        var observations = OBSERVATIONS.get();
        if (observations != null) {
            for (var observation : observations) {
                if (observation.subject == subject && observation.pool.id().equals(pool)) {
                    before = Math.min(before, observation.notified);
                    source = observation.source;
                    break;
                }
            }
            if (remaining >= before) return;
            for (var observation : observations)
                if (observation.subject == subject && observation.pool.id().equals(pool))
                    observation.notified = Math.min(observation.notified, remaining);
        }
        if (source != null)
            NeoForge.EVENT_BUS.post(new ShieldDamageCommitEvent(subject, source, pool, before, remaining));
    }

    private static void reconcileObservations(Entity subject, ResourceLocation pool, float remaining) {
        var observations = OBSERVATIONS.get();
        if (observations == null) return;
        for (var observation : observations)
            if (observation.subject == subject && observation.pool.id().equals(pool))
                observation.notified = Math.min(observation.notified, remaining);
    }

    private static @Nullable VitalSuppressionState state(Entity subject, ResourceLocation pool) {
        synchronized (STATES) {
            var states = STATES.get(subject);
            return states == null ? null : states.get(pool);
        }
    }

    static Map<ResourceLocation, VitalSuppressionState> captureTransfer(Entity subject) {
        synchronized (STATES) {
            var states = STATES.get(subject);
            return states == null ? Map.of() : Map.copyOf(states);
        }
    }

    static void bindTransfer(Entity previous, Entity replacement, Map<ResourceLocation, VitalSuppressionState> states, long delta) {
        if (states.isEmpty()) return;
        synchronized (STATES) {
            STATES.remove(previous);
            for (var state : states.values()) {
                state.rebaseClock(delta);
                SuppressionSubject.rebind(state, replacement);
            }
            STATES.put(replacement, new HashMap<>(states));
        }
        for (var entry : states.entrySet()) {
            var adapter = pool(entry.getKey());
            if (supports(adapter, replacement))
                ceiling(adapter, replacement, entry.getValue().ceiling(now(replacement)));
        }
    }

    private static boolean valid(float amount) {
        return Float.isFinite(amount) && amount >= 0;
    }

    private static long now(Entity subject) {
        return subject.level().getGameTime();
    }

    private static void requireDuration(int duration) {
        if (duration < 1 && duration != VitalSuppressionService.UNTIL_RELEASED) {
            throw new IllegalArgumentException("Duration must be positive or source-owned");
        }
    }

    private static void requireServer(Entity subject) {
        if (!(subject.level() instanceof ServerLevel level) || !level.getServer().isSameThread())
            throw new IllegalStateException("Shield suppression requires the server thread");
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!EntityVitalTransferRuntime.retainLeaving(event.getEntity())) clear(event.getEntity());
    }

    @SubscribeEvent
    public static void clonePlayer(PlayerEvent.Clone event) {
        if (!event.isWasDeath()) return;
        clear(event.getOriginal());
        clear(event.getEntity());
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        List<Entity> subjects;
        synchronized (STATES) {
            subjects = STATES.keySet().stream()
                    .filter(entity -> entity.level().getServer() == event.getServer()).toList();
        }
        subjects.forEach(ShieldSuppressionRuntime::clear);
    }

    static void clear(Entity subject) {
        Map<ResourceLocation, VitalSuppressionState> states;
        synchronized (STATES) {
            states = STATES.remove(subject);
        }
        if (states != null) for (var id : states.keySet()) {
            var adapter = pool(id);
            if (supports(adapter, subject)) ceiling(adapter, subject, Float.POSITIVE_INFINITY);
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        synchronized (STATES) {
            var entities = STATES.entrySet().iterator();
            while (entities.hasNext()) {
                var entry = entities.next();
                var subject = entry.getKey();
                if (subject.level().getServer() != event.getServer()) continue;
                var states = entry.getValue().entrySet().iterator();
                while (states.hasNext()) {
                    var poolState = states.next();
                    var adapter = pool(poolState.getKey());
                    if (!supports(adapter, subject)) {
                        states.remove();
                        continue;
                    }
                    boolean empty = poolState.getValue().prune(now(subject));
                    float ceiling = poolState.getValue().ceiling(now(subject));
                    if (!ceiling(adapter, subject, ceiling)) {
                        states.remove();
                        continue;
                    }
                    if (empty) {
                        states.remove();
                        continue;
                    }
                    float current = current(adapter, subject);
                    if (valid(current) && current > ceiling) write(adapter, subject, ceiling);
                }
                if (entry.getValue().isEmpty()) entities.remove();
            }
        }
    }

    private record RegisteredPool(ResourceLocation id, ShieldPoolAdapter adapter) {
    }

    private static final class Observation {
        final Entity subject;
        final RegisteredPool pool;
        final DamageSource source;
        float notified;

        Observation(Entity subject, RegisteredPool pool, DamageSource source, float before) {
            this.subject = subject;
            this.pool = pool;
            this.source = source;
            this.notified = before;
        }
    }

    private static final class DamageScope implements ShieldSuppressionService.Scope {
        private final ArrayDeque<Observation> observations;
        private final List<Observation> captured;
        private boolean closed;

        private DamageScope(ArrayDeque<Observation> observations, List<Observation> captured) {
            this.observations = observations;
            this.captured = captured;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            try {
                for (var observation : captured) {
                    float after = current(observation.pool.adapter(), observation.subject);
                    recordCommitted(observation.subject, observation.pool.id(), after);
                    notifyLoss(observation.subject, observation.pool.id(), observation.notified, after, observation.source);
                }
            } finally {
                for (var observation : captured) observations.remove(observation);
                if (observations.isEmpty()) OBSERVATIONS.remove();
            }
        }
    }

    private record Lease(SuppressionSubject owner, ResourceLocation source, long token, ResourceLocation poolId,
                         VitalSuppressionState state) implements ShieldSuppressionLease {
        @Override
        public @Nullable Entity subject() {
            return owner.get();
        }

        public boolean isActive() {
            var entity = subject();
            return entity != null && enabled(pool(poolId)) && ShieldSuppressionRuntime.state(entity, poolId) == state
                    && state.active(source, token, now(entity));
        }

        public boolean refresh(int durationTicks) {
            requireDuration(durationTicks);
            var entity = subject();
            if (entity == null || !enabled(pool(poolId)) || ShieldSuppressionRuntime.state(entity, poolId) != state)
                return false;
            requireServer(entity);
            return state.refresh(source, token, now(entity), durationTicks);
        }

        public void close() {
            var entity = subject();
            if (entity == null || ShieldSuppressionRuntime.state(entity, poolId) != state) return;
            requireServer(entity);
            state.release(source, token);
            var adapter = pool(poolId);
            if (supports(adapter, entity)) ceiling(adapter, entity, state.ceiling(now(entity)));
        }
    }
}
