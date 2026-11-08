package org.academy.internal.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.*;
import org.academy.internal.common.network.EntityExecutionStatePacket;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.mixin.common.LivingEntityDamageInvoker;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** One server tick queue owns preparation, exactly-once death settlement and cleanup retries. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class EntityExecutionRuntime {
    private static final Map<Entity, Session> PREPARING = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final Map<TerminalKey, Boolean> TERMINAL = Collections.synchronizedMap(new HashMap<>());
    private static final ReferenceQueue<Entity> TERMINAL_COLLECTED = new ReferenceQueue<>();
    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<Identifier, EntityExecutionProvider> PROVIDERS = new ConcurrentHashMap<>();
    private static final AtomicLong GENERATIONS = new AtomicLong();
    private static final ThreadLocal<Session> DEATH_SCOPE = new ThreadLocal<>();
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
                authorizationStillValid);
        if (!session.authorized()) return null;
        PREPARING.put(target, session);
        SESSIONS.put(context.executionId(), session);
        prepareProviders(session);
        session.broadcast(EntityExecutionStatePacket.PREPARING, delayTicks);
        return session;
    }

    /** Damage completion has its own receipt; ordinary preparation keeps its alive-target requirement. */
    public static @Nullable EntityExecutionHandle completeLethalDamage(
            org.academy.api.server.damage.HealthDamageObservations.LethalReceipt receipt) {
        Objects.requireNonNull(receipt, "receipt");
        try {
            if (!receipt.claim()) return null;
            var actor = receipt.actor();
            var target = receipt.target();
            if (actor == target || isTerminal(target) || !(target.level() instanceof ServerLevel level)) return null;
            if (receipt.source().getEntity() != actor
                    && PvpSetting.resolveAttacker(receipt.source()) != actor) return null;
            var context = new EntityExecutionContext(UUID.randomUUID(), actor, target, receipt.source(), receipt.reason(),
                    GENERATIONS.incrementAndGet());
            var session = new Session(context, level, level.getServer().getTickCount(), receipt::stillValid, true);
            session.deathProcedureEntered = receipt.deathCompleted();
            if (!session.authorized()) return null;
            var pending = PREPARING.get(target);
            if (pending != null) pending.cancel();
            SESSIONS.put(context.executionId(), session);
            prepareProviders(session);
            if (!session.authorized()) {
                session.releaseProviders();
                SESSIONS.remove(context.executionId(), session);
                return null;
            }
            session.commit();
            return session;
        } catch (RuntimeException failure) {
            AcademyCraft.LOGGER.warn("Lethal damage completion failed for {}", receipt.target().getUUID(), failure);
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
        synchronized (TERMINAL) {
            cleanTerminalReferences();
            return TERMINAL.containsKey(new TerminalKey(entity, null))
                    || entity.level().isClientSide() && clientTerminal.test(entity);
        }
    }

    public static void installClientTerminalPredicate(Predicate<Entity> predicate) {
        clientTerminal = Objects.requireNonNull(predicate);
    }

    public static boolean isDeathCommit(LivingEntity entity) {
        var session = DEATH_SCOPE.get();
        return session != null && session.context.target() == entity
                && session.level.getServer().isSameThread();
    }

    public static boolean tryBeginDeathProcedure(LivingEntity entity) {
        if (!isDeathCommit(entity)) return !isTerminal(entity);
        var session = DEATH_SCOPE.get();
        if (session.deathProcedureEntered) return false;
        session.deathProcedureEntered = true;
        return true;
    }

    public static void onDeathEvent(LivingEntity entity) {
        var session = DEATH_SCOPE.get();
        if (session != null && session.context.target() == entity) session.deathEventObserved = true;
    }

    public static boolean tryBeginDeathLoot(LivingEntity entity) {
        if (!isDeathCommit(entity)) return !isTerminal(entity);
        var session = DEATH_SCOPE.get();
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
        event.setCanceled(false);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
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
        synchronized (TERMINAL) {
            cleanTerminalReferences();
            TERMINAL.keySet().removeIf(key -> {
                var entity = key.get();
                return entity == null || entity.level().getServer() == event.getServer();
            });
        }
    }

    private static void markTerminal(Entity entity) {
        synchronized (TERMINAL) {
            cleanTerminalReferences();
            TERMINAL.put(new TerminalKey(entity, TERMINAL_COLLECTED), true);
        }
    }

    private static void cleanTerminalReferences() {
        for (var key = TERMINAL_COLLECTED.poll(); key != null; key = TERMINAL_COLLECTED.poll()) TERMINAL.remove(key);
    }

    private static final class TerminalKey extends WeakReference<Entity> {
        private final int hash;
        TerminalKey(Entity entity, ReferenceQueue<Entity> queue) {
            super(entity, queue);
            hash = System.identityHashCode(entity);
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) {
            return this == other || other instanceof TerminalKey key && get() != null && get() == key.get();
        }
    }

    private static final class Session implements EntityExecutionHandle {
        private final EntityExecutionContext context;
        private final ServerLevel level;
        private final UUID targetId;
        private final int targetEntityId;
        private final long commitTick;
        private final BooleanSupplier authorizationStillValid;
        private final boolean lethalCompletion;
        private final List<EntityExecutionProvider> providers = new ArrayList<>();
        private final Map<String, String> controllers = new HashMap<>();
        private final Set<String> reports = new LinkedHashSet<>();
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

        private Session(EntityExecutionContext context, ServerLevel level, long commitTick,
                        BooleanSupplier authorizationStillValid) {
            this(context, level, commitTick, authorizationStillValid, false);
        }

        private Session(EntityExecutionContext context, ServerLevel level, long commitTick,
                        BooleanSupplier authorizationStillValid, boolean lethalCompletion) {
            this.context = context;
            this.level = level;
            this.targetId = context.target().getUUID();
            this.targetEntityId = context.target().getId();
            this.commitTick = commitTick;
            this.authorizationStillValid = authorizationStillValid;
            this.lethalCompletion = lethalCompletion;
            receipt = new EntityExecutionReceipt(context.executionId(), context.target().getUUID(),
                    false, true, List.of("Awaiting death commit"));
        }

        private boolean authorized() {
            var actor = context.actor();
            var target = context.target();
            return target.getUUID().equals(targetId) && target.getId() == targetEntityId
                    && actor.level() == level && target.level() == level && actor.isAlive()
                    && (lethalCompletion ? org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime.effectiveHealth(target) <= 0
                            : target.isAlive())
                    && !actor.isSpectator()
                    && !(target instanceof Player player && (player.isCreative() || player.isSpectator()))
                    && !actor.isRemoved() && !target.isRemoved()
                    && !(actor instanceof ServerPlayer player && player.hasDisconnected())
                    && level.getEntity(target.getUUID()) == target
                    && !(actor instanceof Player player && (CtaFriendlyFireWhitelist.shouldProtect(player, target)
                            || PvpSetting.shouldPrevent(player, target)))
                    && authorizationStillValid.getAsBoolean();
        }

        private void advance() {
            long tick = level.getServer().getTickCount();
            if (state == EntityExecutionState.PREPARING) {
                if (!authorized()) {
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
                        context.target().getUUID(), executionId(), controllers));
            }
            references = new EntityExecutionReferences(context.target());
            var target = context.target();
            var previous = DEATH_SCOPE.get();
            DEATH_SCOPE.set(this);
            try {
                if (lethalCompletion && (deathProcedureEntered || ((LivingEntityDamageInvoker) target).academy$isDead())) {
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
                    target.die(context.source());
                    if (!(target instanceof ServerPlayer) && (!deathProcedureEntered
                            || !((LivingEntityDamageInvoker) target).academy$isDead())) {
                        settleFallback();
                    }
                }
                ((LivingEntityDamageInvoker) target).academy$setDead(true);
                target.setPose(Pose.DYING);
                deathSettled = !(target instanceof ServerPlayer) || deathProcedureEntered;
            } catch (RuntimeException exception) {
                reports.add("Death settlement failed: " + exception.getClass().getSimpleName());
            } finally {
                if (previous == null) DEATH_SCOPE.remove();
                else DEATH_SCOPE.set(previous);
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
            cleanup();
        }

        private void settleFallback() {
            var target = context.target();
            if (!deathEventObserved) CommonHooks.onLivingDeath(target, context.source());
            if (!deathProcedureEntered) {
                context.actor().killedEntity(level, target, context.source());
                var credit = target.getKillCredit();
                if (credit != null) credit.awardKillScore(target, context.source());
            }
            ((LivingEntityDamageInvoker) target).academy$setDead(true);
            if (!deathLootObserved) {
                target.gameEvent(GameEvent.ENTITY_DIE);
                ((LivingEntityDamageInvoker) target).academy$dropAllDeathLoot(level, context.source());
            }
            level.broadcastEntityEvent(target, (byte) 3);
        }

        private void cleanup() {
            lastCleanupTick = level.getServer().getTickCount();
            var target = context.target();
            boolean worldRemaining = false;
            try {
                if (!(target instanceof ServerPlayer)) worldRemaining = EntityExecutionWorldCleanup.clean(level, target, targetId);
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
            receipt = new EntityExecutionReceipt(executionId(), target.getUUID(), deathSettled,
                    worldRemaining, currentReports, target instanceof ServerPlayer
                            ? List.of() : EntityExecutionWorldCleanup.residualIndexes(level, target, targetId));
            if (!deathSettled) state = EntityExecutionState.FAILED;
            else if (worldRemaining || externalRemaining) state = EntityExecutionState.PENDING_EXTERNAL_CLEANUP;
            else if (!waitingClients.isEmpty()) state = EntityExecutionState.PENDING_CLIENT_CLEANUP;
            else state = EntityExecutionState.VERIFIED;
            if (state == EntityExecutionState.VERIFIED) SESSIONS.remove(executionId(), this);
        }

        private void broadcast(int phase, int delayTicks) {
            var packet = EntityExecutionStatePacket.of(context, phase, delayTicks);
            for (var observer : level.players()) {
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

        @Override public UUID executionId() { return context.executionId(); }
        @Override public EntityExecutionState state() { return state; }
        @Override public EntityExecutionReceipt receipt() { return receipt; }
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
