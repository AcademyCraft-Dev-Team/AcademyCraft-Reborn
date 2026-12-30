package org.academy.internal.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilitySoundFeedback;
import org.academy.api.server.ability.AcceleratorVisualEffects;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.entity.*;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.program.ProgramDamage;
import org.academy.internal.common.authority.CallerAuthority;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.network.EntityExecutionStatePacket;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.academy.internal.server.terminal.ControlTerminal;
import org.academy.mixin.common.LivingEntityDamageInvoker;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** One server tick queue owns preparation, exactly-once death settlement and cleanup retries. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class EntityExecutionRuntime {
    private static final Map<Entity, Session> PREPARING = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final WeakIdentitySet<Entity> TERMINAL = new WeakIdentitySet<>();
    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<Identifier, EntityExecutionProvider> PROVIDERS = new ConcurrentHashMap<>();
    private static final AtomicLong GENERATIONS = new AtomicLong();
    private static final ThreadLocal<@Nullable Session> DEATH_SCOPE = new ThreadLocal<>();
    private static volatile Predicate<Entity> clientTerminal = entity -> false;

    private EntityExecutionRuntime() {
    }

    public static @Nullable EntityExecutionHandle authorize(LivingEntity actor, LivingEntity target,
            DamageSource source, Identifier reason, int delayTicks) {
        double maximumDistance = Math.min(128.0, actor.distanceTo(target) + 4.0);
        return authorize(actor, target, source, reason, delayTicks,
                () -> actor.distanceToSqr(target) <= maximumDistance * maximumDistance);
    }

    public static @Nullable EntityExecutionHandle authorize(LivingEntity actor, LivingEntity target,
            DamageSource source, Identifier reason, int delayTicks, BooleanSupplier authorizationStillValid) {
        return prepare(actor, target, source, reason, delayTicks, authorizationStillValid, false);
    }

    public static @Nullable EntityExecutionHandle prepare(LivingEntity actor, LivingEntity target,
            DamageSource source, Identifier reason, int delayTicks, BooleanSupplier authorizationStillValid, boolean stalledDeath) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(authorizationStillValid, "authorizationStillValid");
        if (!(target.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            throw new IllegalStateException("Execution authorization requires the owning server thread");
        }
        if (delayTicks < 1 || delayTicks > 1200) throw new IllegalArgumentException("Invalid preparation duration");
        if (actor == target || isPreparing(target) || isTerminal(target) || source.getEntity() != actor) return null;
        var context = new EntityExecutionContext(UUID.randomUUID(), actor, target, source, reason,
                GENERATIONS.incrementAndGet());
        var session = new Session(context, level, level.getServer().getTickCount() + delayTicks,
                authorizationStillValid, stalledDeath);
        if (stalledDeath) session.skipDeathProcedure = EntityDeathRuntime.hasCompletedDeath(target);
        if (session.unauthorized()) return null;
        PREPARING.put(target, session);
        SESSIONS.put(context.executionId(), session);
        prepareProviders(session);
        session.broadcast(EntityExecutionStatePacket.PREPARING, delayTicks);
        return session;
    }

    /** Damage completion has its own receipt; ordinary preparation keeps its alive-target requirement. */
    public static @Nullable EntityExecutionHandle completeLethalDamage(
            HealthDamageObservations.LethalReceipt receipt) {
        Objects.requireNonNull(receipt, "receipt");
        try {
            if (!receipt.claim()) return null;
            return completeLethal(receipt.actor(), receipt.target(), receipt.source(), receipt.reason(),
                    receipt::stillValid, receipt.deathCompleted());
        } catch (RuntimeException failure) {
            AcademyCraft.LOGGER.warn("Lethal damage completion failed for {}", receipt.target().getUUID(), failure);
            return null;
        }
    }

    public static final int ABYSS_DEATH_GRACE_TICKS = 20;

    public static void completeAbyss(ServerPlayer actor, LivingEntity target, DamageSource source,
                                     Identifier reason, BooleanSupplier stillValid) {
        if (!CallerAuthority.after(EntityExecutionRuntime.class, "completeAbyss")
                .isOriginalClass(ProgramDamage.class)) return;
        scheduleAbyssExecution(actor, target, source, reason, stillValid, ABYSS_DEATH_GRACE_TICKS);
    }

    /** Reserves a grace period so the entity's own death flow can finish; only executes if it refuses to die. */
    public static @Nullable EntityExecutionHandle scheduleAbyssExecution(ServerPlayer actor, LivingEntity target,
            DamageSource source, Identifier reason, BooleanSupplier stillValid, int graceTicks) {
        if (!(target.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return null;
        if (actor == target || isTerminal(target)) return null;
        if (target.isRemoved() || ((LivingEntityDamageInvoker) target).academy$isDead()
                || EntityDeathRuntime.hasCompletedDeath(target)) return null;
        var pending = PREPARING.get(target);
        if (pending != null) return pending;
        var context = new EntityExecutionContext(UUID.randomUUID(), actor, target, source, reason,
                GENERATIONS.incrementAndGet());
        var session = new Session(context, level, level.getServer().getTickCount() + Math.max(1, graceTicks),
                stillValid, false, true);
        if (session.unauthorized()) return null;
        PREPARING.put(target, session);
        SESSIONS.put(context.executionId(), session);
        prepareProviders(session);
        return session;
    }

    private static @Nullable EntityExecutionHandle completeLethal(LivingEntity actor, LivingEntity target,
            DamageSource source, Identifier reason, BooleanSupplier stillValid, boolean deathCompleted) {
        try {
            if (actor == target || isTerminal(target) || !(target.level() instanceof ServerLevel level)) return null;
            if (source.getEntity() != actor && PvpSetting.resolveAttacker(source) != actor) return null;
            var context = new EntityExecutionContext(UUID.randomUUID(), actor, target, source, reason,
                    GENERATIONS.incrementAndGet());
            var session = new Session(context, level, level.getServer().getTickCount(), stillValid, true);
            session.deathProcedureEntered = deathCompleted;
            if (session.unauthorized()) return null;
            var pending = PREPARING.get(target);
            if (pending != null) pending.cancel();
            SESSIONS.put(context.executionId(), session);
            prepareProviders(session);
            if (session.unauthorized()) {
                session.releaseProviders();
                SESSIONS.remove(context.executionId(), session);
                return null;
            }
            session.commit();
            return session;
        } catch (RuntimeException failure) {
            AcademyCraft.LOGGER.warn("Lethal damage completion failed for {}", target.getUUID(), failure);
            return null;
        }
    }

    private static void prepareProviders(Session session) {
        var context = session.context;
        var target = context.target();
        for (var provider : PROVIDERS.values()) {
            try {
                provider.authorize(context);
                session.providers.add(provider);
                provider.controllerId(target).ifPresent(identity ->
                        session.controllers.put(provider.id().toString(), identity));
            } catch (RuntimeException exception) {
                session.reports.add(provider.id() + " authorization failed: " + exception.getClass().getSimpleName());
                // Optional backend failure leaves the main execution path available.
            }
        }
    }

    /** Immediate administrator settlement of an exact loaded instance, including stale corpses. */
    public static boolean completeTerminalRemoval(ServerPlayer actor, LivingEntity target, DamageSource source,
                                                   UUID indexedId) {
        if (!(target.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || actor.level().getServer() != level.getServer()
                || !ControlTerminal.authorizesRemoval(actor, target)) return false;
        if (isTerminal(target)) {
            return target instanceof ServerPlayer || EntityExecutionWorldCleanup.clean(level, target, indexedId);
        }

        var pending = PREPARING.get(target);
        if (pending != null) pending.cancel();
        var context = new EntityExecutionContext(UUID.randomUUID(), actor, target, source,
                AcademyCraft.academy("control_terminal"), GENERATIONS.incrementAndGet());
        var session = new Session(context, level, level.getServer().getTickCount(), () -> true);
        session.indexedId = indexedId;
        session.skipDeathProcedure = EntityDeathRuntime.hasCompletedDeath(target);
        session.commit();
        return session.receipt.deathSettled() && !session.receipt.worldReferencesRemain();
    }

    public static AutoCloseable registerProvider(EntityExecutionProvider provider) {
        Objects.requireNonNull(provider, "provider");
        if (PROVIDERS.putIfAbsent(provider.id(), provider) != null) {
            throw new IllegalStateException("Execution provider already registered: " + provider.id());
        }
        return () -> PROVIDERS.remove(provider.id(), provider);
    }

    public static boolean isPreparing(Entity entity) {
        return PREPARING.containsKey(entity);
    }

    public static boolean isTerminal(Entity entity) {
        return TERMINAL.contains(entity)
                || entity.level().isClientSide() && clientTerminal.test(entity);
    }

    public static void installClientTerminalPredicate(Predicate<Entity> predicate) {
        clientTerminal = Objects.requireNonNull(predicate);
    }

    public static boolean isDeathCommit(LivingEntity entity) {
        return deathCommit(entity) != null;
    }

    private static @Nullable Session deathCommit(LivingEntity entity) {
        var session = DEATH_SCOPE.get();
        return session != null && session.context.target() == entity
                && session.level.getServer().isSameThread() ? session : null;
    }

    public static boolean tryBeginDeathProcedure(LivingEntity entity) {
        var session = deathCommit(entity);
        if (session == null) return !isTerminal(entity);
        if (session.deathProcedureEntered) return false;
        session.deathProcedureEntered = true;
        return true;
    }

    public static void onDeathEvent(LivingEntity entity) {
        var session = DEATH_SCOPE.get();
        if (session != null && session.context.target() == entity) session.deathEventObserved = true;
    }

    public static boolean tryBeginDeathLoot(LivingEntity entity) {
        var session = deathCommit(entity);
        if (session == null) return !isTerminal(entity);
        if (session.deathLootObserved) return false;
        session.deathLootObserved = true;
        return true;
    }

    public static boolean rejectAdmission(Entity entity) {
        if (entity instanceof Player || !(entity.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return false;
        var saved = EntityExecutionSavedData.get(level.getServer());
        if (saved.contains(entity.getUUID()) || isTerminal(entity)) return true;
        if (!(entity instanceof LivingEntity living)) return false;
        for (var provider : PROVIDERS.values()) {
            Optional<String> identity;
            try {
                identity = provider.controllerId(living);
            } catch (RuntimeException exception) {
                continue;
            }
            if (identity.isEmpty()) continue;
            for (var tombstone : saved.tombstones()) {
                if (identity.get().equals(tombstone.controllers().get(provider.id().toString()))) return true;
            }
        }
        return false;
    }

    public static void acknowledge(ServerPlayer observer, UUID executionId, UUID targetId, boolean clean) {
        var session = SESSIONS.get(executionId);
        if (session != null && session.context.target().getUUID().equals(targetId)
                && session.waitingClients.contains(observer.getUUID()) && clean) {
            session.waitingClients.remove(observer.getUUID());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onJoin(EntityJoinLevelEvent event) {
        if (rejectAdmission(event.getEntity())) {
            markTerminal(event.getEntity());
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onDeath(LivingDeathEvent event) {
        if (!isDeathCommit(event.getEntity())) return;
        onDeathEvent(event.getEntity());
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        TERMINAL.drain();
        for (var session : List.copyOf(SESSIONS.values())) {
            if (session.level.getServer() == event.getServer()) session.advance();
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        for (var session : List.copyOf(SESSIONS.values())) {
            if (session.level.getServer() != event.getServer()) continue;
            session.releaseProviders();
            SESSIONS.remove(session.executionId());
            PREPARING.remove(session.context.target());
        }
        TERMINAL.removeIf(entity -> entity.level().getServer() == event.getServer());
    }

    private static void markTerminal(Entity entity) {
        TERMINAL.add(entity);
    }

    private static final class Session implements EntityExecutionHandle {
        private final EntityExecutionContext context;
        private final ServerLevel level;
        private final UUID targetId;
        private final int targetEntityId;
        private final long commitTick;
        private final BooleanSupplier authorizationStillValid;
        private final boolean lethalCompletion;
        private final boolean abyssGrace;
        private @Nullable UUID indexedId;
        private boolean skipDeathProcedure;
        private final List<EntityExecutionProvider> providers = new ArrayList<>();
        private final Map<String, String> controllers = new HashMap<>();
        private final Set<String> reports = new LinkedHashSet<>();
        private final @Nullable PrecisionTarget binding;
        private final Set<UUID> waitingClients = new HashSet<>();
        private volatile EntityExecutionState state = EntityExecutionState.PREPARING;
        private volatile EntityExecutionReceipt receipt;
        private @Nullable EntityExecutionReferences references;
        private boolean deathProcedureEntered;
        private boolean deathEventObserved;
        private boolean deathLootObserved;
        private boolean deathSettled;
        private boolean providerFailure;
        private boolean removalBroadcastStarted;
        private long lastCleanupTick = Long.MIN_VALUE;
        private long cleanupAfterTick;

        private Session(EntityExecutionContext context, ServerLevel level, long commitTick,
                        BooleanSupplier authorizationStillValid) {
            this(context, level, commitTick, authorizationStillValid, false);
        }

        private Session(EntityExecutionContext context, ServerLevel level, long commitTick,
                        BooleanSupplier authorizationStillValid, boolean lethalCompletion) {
            this(context, level, commitTick, authorizationStillValid, lethalCompletion, false);
        }

        private Session(EntityExecutionContext context, ServerLevel level, long commitTick,
                        BooleanSupplier authorizationStillValid, boolean lethalCompletion, boolean abyssGrace) {
            this.context = context;
            binding = PrecisionTarget.current(context.actor());
            this.level = level;
            this.targetId = context.target().getUUID();
            this.targetEntityId = context.target().getId();
            this.commitTick = commitTick;
            this.authorizationStillValid = authorizationStillValid;
            this.lethalCompletion = lethalCompletion;
            this.abyssGrace = abyssGrace;
            receipt = new EntityExecutionReceipt(context.executionId(), context.target().getUUID(),
                    false, true, List.of(abyssGrace ? "Awaiting natural death completion" : "Awaiting death commit"));
        }

        private boolean unauthorized() {
            var actor = context.actor();
            var target = context.target();
            return !(target.getUUID().equals(targetId) && target.getId() == targetEntityId
                    && !MisakaVitalState.protects(target)
                    && (actor.level() == level || !lethalCompletion && binding != null && binding.entity() == target
                            && binding.level() == level && binding.valid()
                            || lethalCompletion && ProgramDamage
                            .permitsLethal(context.source(), actor, target))
                    && target.level() == level && actor.isAlive()
                    && (lethalCompletion || abyssGrace
                            ? TrueHealthOffsetRuntime.effectiveHealth(target) <= 0
                            : target.isAlive())
                    && !actor.isSpectator()
                    && !(target instanceof Player player && (player.isCreative() || player.isSpectator()))
                    && !actor.isRemoved() && !target.isRemoved()
                    && !(actor instanceof ServerPlayer player && player.hasDisconnected())
                    && level.getEntity(target.getUUID()) == target
                    && !(actor instanceof Player player && (CtaFriendlyFireWhitelist.shouldProtect(player, target)
                            || PvpSetting.shouldPrevent(player, target)))
                    && authorizationStillValid.getAsBoolean());
        }

        private void advance() {
            long tick = level.getServer().getTickCount();
            if (state == EntityExecutionState.PREPARING) {
                var target = context.target();
                if (abyssGrace && (target.isRemoved() || ((LivingEntityDamageInvoker) target).academy$isDead()
                        || EntityDeathRuntime.hasCompletedDeath(target))) {
                    deathSettled = true;
                    cancel();
                } else if (unauthorized()) {
                    cancel();
                } else if (tick >= commitTick) {
                    commit();
                }
            } else if (state != EntityExecutionState.CANCELLED && state != EntityExecutionState.FAILED
                    && tick - lastCleanupTick >= 10) {
                cleanup();
            }
        }

        private void commit() {
            state = EntityExecutionState.COMMITTED;
            PREPARING.remove(context.target());
            markTerminal(context.target());
            if (!(context.target() instanceof Player)) {
                EntityExecutionSavedData.get(level.getServer()).put(new EntityExecutionSavedData.Tombstone(
                        cleanupId(), executionId(), controllers));
            }
            references = new EntityExecutionReferences(context.target());
            var target = context.target();
            var previous = DEATH_SCOPE.get();
            DEATH_SCOPE.set(this);
            try {
                if (skipDeathProcedure || lethalCompletion
                        && (deathProcedureEntered || ((LivingEntityDamageInvoker) target).academy$isDead())) {
                    // The original damage already completed vanilla death. Only finish cleanup.
                    deathProcedureEntered = true;
                    deathEventObserved = true;
                    deathLootObserved = true;
                } else {
                    target.setHealth(0.0f);
                    target.setLastHurtByMob(context.actor());
                    if (context.actor() instanceof Player player) target.setLastHurtByPlayer(player, 100);
                    target.getCombatTracker().recordDamage(context.source(), Math.max(1.0f, target.getMaxHealth()));
                    ((LivingEntityDamageInvoker) target).academy$setLastDamageSource(context.source());
                    deathSettled = EntityDeathService.completeLethalDamage(level, target, context.source());
                }
                ((LivingEntityDamageInvoker) target).academy$setDead(true);
                target.setPose(Pose.DYING);
                deathSettled = deathSettled || (skipDeathProcedure || lethalCompletion) && deathProcedureEntered;
            } catch (RuntimeException exception) {
                reports.add("Death settlement failed: " + exception.getClass().getSimpleName());
            } finally {
                if (previous == null) DEATH_SCOPE.remove();
                else DEATH_SCOPE.set(previous);
            }
            if (deathSettled && !lethalCompletion && !skipDeathProcedure
                    && Skills.CROSSING_THE_ABYSS.getId().equals(context.reason())) {
                AbilitySoundFeedback.play(level, target.position(), SoundEvents.CROSSING_THE_ABYSS.get(),
                        SoundSource.PLAYERS, 1.2f, 0.7f);
                AcceleratorVisualEffects.abyssSeparateFinish(context.actor(), target);
            }
            for (var provider : providers) {
                try {
                    var result = provider.commit(context);
                    reports.add(provider.id() + " " + result.detail());
                } catch (RuntimeException exception) {
                    providerFailure = true;
                    reports.add(provider.id() + " commit failed: " + exception.getClass().getSimpleName());
                }
            }
            if (lethalCompletion && !(target instanceof ServerPlayer)) {
                cleanupAfterTick = level.getServer().getTickCount() + 20L;
                lastCleanupTick = level.getServer().getTickCount();
                receipt = new EntityExecutionReceipt(executionId(), target.getUUID(), deathSettled,
                        true, List.of("Death animation pending"));
            }
            cleanup();
        }

        private void cleanup() {
            if (level.getServer().getTickCount() < cleanupAfterTick) return;
            lastCleanupTick = level.getServer().getTickCount();
            var target = context.target();
            boolean worldRemaining = false;
            try {
                if (!(target instanceof ServerPlayer)) EntityExecutionWorldCleanup.removeReferences(level, target, cleanupId());
                if (references != null) references.clean();
            } catch (RuntimeException exception) {
                worldRemaining = true;
                reports.add("World cleanup pending: " + exception.getClass().getSimpleName());
            }
            boolean externalRemaining = providerFailure || references != null && references.referencesRemain();
            var currentReports = new ArrayList<>(reports);
            for (var provider : providers) {
                try {
                    var result = provider.inspect(context);
                    externalRemaining |= result.survivalReferencesRemain();
                    currentReports.add(provider.id() + " " + result.detail());
                } catch (RuntimeException exception) {
                    externalRemaining = true;
                    currentReports.add(provider.id() + " inspection failed: " + exception.getClass().getSimpleName());
                }
            }
            waitingClients.removeIf(id -> {
                var observer = level.getServer().getPlayerList().getPlayer(id);
                return observer == null || observer.level() != level;
            });
            if (!(target instanceof ServerPlayer)) broadcast(EntityExecutionStatePacket.REMOVED, 0);
            var residual = target instanceof ServerPlayer
                    ? List.<String>of() : EntityExecutionWorldCleanup.residualIndexes(level, target, cleanupId());
            worldRemaining |= !residual.isEmpty();
            receipt = new EntityExecutionReceipt(executionId(), target.getUUID(), deathSettled,
                    worldRemaining, currentReports, residual);
            if (!deathSettled) state = EntityExecutionState.FAILED;
            else if (worldRemaining || externalRemaining) state = EntityExecutionState.PENDING_EXTERNAL_CLEANUP;
            else if (!waitingClients.isEmpty()) state = EntityExecutionState.PENDING_CLIENT_CLEANUP;
            else state = EntityExecutionState.VERIFIED;
            if (state == EntityExecutionState.VERIFIED) SESSIONS.remove(executionId(), this);
        }

        private UUID cleanupId() {
            return indexedId == null ? targetId : indexedId;
        }

        private void broadcast(int phase, int delayTicks) {
            var packet = EntityExecutionStatePacket.of(context, phase, delayTicks);
            for (var observer : level.players()) {
                if (!ServerPlayerUtil.isOnline(observer)) continue;
                if (phase == EntityExecutionStatePacket.REMOVED && removalBroadcastStarted) {
                    if (!waitingClients.contains(observer.getUUID())) continue;
                } else {
                    if (observer.distanceToSqr(context.target()) > 256.0 * 256.0) continue;
                    if (phase == EntityExecutionStatePacket.REMOVED) waitingClients.add(observer.getUUID());
                }
                MisakaNetworkServer.send(observer, packet);
            }
            if (phase == EntityExecutionStatePacket.REMOVED) removalBroadcastStarted = true;
        }

        @Override public @NonNull UUID executionId() { return context.executionId(); }
        @Override public @NonNull EntityExecutionState state() { return state; }
        @Override public @NonNull EntityExecutionReceipt receipt() { return receipt; }
        @Override public boolean tick() { return state == EntityExecutionState.PREPARING; }

        @Override
        public void cancel() {
            if (!level.getServer().isSameThread()) throw new IllegalStateException("Execution cancellation requires server thread");
            if (state != EntityExecutionState.PREPARING) return;
            state = EntityExecutionState.CANCELLED;
            PREPARING.remove(context.target());
            SESSIONS.remove(executionId(), this);
            broadcast(EntityExecutionStatePacket.CANCELLED, 0);
            releaseProviders();
        }

        private void releaseProviders() {
            for (var provider : providers) {
                try {
                    provider.release(context);
                } catch (RuntimeException exception) {
                    AcademyCraft.getLogger().warn("Unable to release execution provider {}", provider.id(), exception);
                }
            }
        }
    }
}
