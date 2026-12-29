package org.academy.internal.common.ability.accelerator.reflection;

import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.internal.common.ability.Skills;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.SurvivalDefense;
import org.academy.api.server.entity.SurvivalDefenseLease;
import org.academy.api.server.entity.SurvivalDefenseProfile;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.internal.server.entity.EntityDeathRuntime;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalImmunityLease;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.ref.WeakReference;
import org.academy.internal.common.authority.CallerAuthority;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side health-state maintenance, removal recovery, and observer reconstruction.
 */
public final class VectorReflectionRuntime {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final long OBSERVER_REBUILD_COOLDOWN = 20L;
    private final MinecraftServer server;
    private final Map<UUID, Anchor> anchors = new ConcurrentHashMap<>();
    private boolean stopping;

    public VectorReflectionRuntime(MinecraftServer server) {
        this.server = Objects.requireNonNull(server);
    }

    /** Rejects a death attempt before death observers can perform irreversible side effects. */
    public static boolean preventDeath(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || EntityExecutionService.isTerminal(player)
                || EntityExecutionService.isDeathCommit(player) || EntityDeathRuntime.isLethal(player)
                || !VectorReflection.Server.usesFullInstanceProtection(player)) return false;
        VectorReflection.Server.maintainProtection(player);
        return true;
    }

    public static void maintain(@Nullable ServerPlayer player) {
        if (player == null) return;
        var runtime = existing(player.level().getServer());
        if (runtime != null) runtime.maintainPlayer(player);
    }

    private void maintainPlayer(ServerPlayer player) {
        requireServerThread();
        if (stopping) return;
        ControlSovereignty.maintain(player, Skills.VECTOR_REFLECTION.get().getKey(), VectorReflection.Server.isActive(player));
        var anchor = anchors.computeIfAbsent(player.getUUID(), ignored -> new Anchor(player));
        var previous = anchor.player.get();
        if (previous != null && previous != player) {
            closeSurvivalDefense(anchor);
            closeTemporalImmunity(anchor);
            EntityControlApi.allowExternalRemoval(previous);
            VectorHealthLedger.disarm(previous);
        }
        VectorHealthLedger.arm(player);
        anchor.player = new WeakReference<>(player);

        EntityControlApi.protectFromExternalRemoval(player);
        maintainSurvivalDefense(player, anchor);
        VectorHealthLedger.repair(player);
        maintainTemporalImmunity(player, anchor);
        sanitize(player, anchor);
        recoverLevelRegistration(player, anchor);
        rebuildObserversIfRequested(player, anchor);
    }

    public static void deactivate(@Nullable ServerPlayer player) {
        if (player == null) return;
        if (isAcademyStateCaller("deactivate")) {
            restoreOriginalInstance(player);
        }
    }

    public static void deactivateForDeath(@Nullable ServerPlayer player) {
        if (player == null) return;
        if (isAcademyStateCaller("deactivateForDeath")) {
            restoreOriginalInstance(player);
        }
    }

    private static void restoreOriginalInstance(ServerPlayer player) {
        ControlSovereignty.maintain(player, Skills.VECTOR_REFLECTION.get().getKey(), false);
        var runtime = existing(player.level().getServer());
        if (runtime == null) return;
        runtime.requireServerThread();
        var anchor = runtime.anchors.remove(player.getUUID());
        closeSurvivalDefense(anchor);
        closeTemporalImmunity(anchor);
        var previous = anchor == null ? null : anchor.player.get();
        if (previous != null && previous != player) {
            EntityControlApi.allowExternalRemoval(previous);
            VectorHealthLedger.disarm(previous);
        }
        EntityControlApi.allowExternalRemoval(player);
        VectorHealthLedger.disarm(player);
    }

    public static void onServerTick(MinecraftServer server) {
        var runtime = existing(server);
        if (runtime == null) return;
        runtime.tick();
    }

    private void tick() {
        requireServerThread();
        if (stopping) return;
        for (var entry : anchors.entrySet()) {
            var player = entry.getValue().player.get();
            if (player == null || player.connection == null || player.hasDisconnected()) {
                if (player != null) deactivate(player);
                else {
                    closeSurvivalDefense(entry.getValue());
                    closeTemporalImmunity(entry.getValue());
                    anchors.remove(entry.getKey(), entry.getValue());
                }
                continue;
            }
            if (!VectorReflection.Server.usesFullInstanceProtection(player)) {
                deactivate(player);
                continue;
            }
            maintain(player);
        }
    }

    /** Called on the owning server thread before survival and temporal services are stopped. */
    public static void shutdown(MinecraftServer server) {
        if (!isAcademyStateCaller("shutdown")) return;
        var runtime = existing(server);
        if (runtime != null) runtime.stop();
    }

    private void stop() {
        requireServerThread();
        if (stopping) return;
        // Logout/removal callbacks can still run after ServerStoppingEvent. They must not
        // reacquire protection, even if persisted skill data still says reflection is enabled.
        stopping = true;
        for (var anchor : anchors.values()) {
            var player = anchor.player.get();
            closeSurvivalDefense(anchor);
            closeTemporalImmunity(anchor);
            if (player == null) continue;
            ControlSovereignty.maintain(player, Skills.VECTOR_REFLECTION.get().getKey(), false);
            EntityControlApi.allowExternalRemoval(player);
            VectorHealthLedger.disarm(player);
        }
        anchors.clear();
    }

    private static @Nullable VectorReflectionRuntime existing(MinecraftServer server) {
        var context = (MinecraftServerContext) server;
        return context.hasAcademyCraftServer()
                ? context.getAcademyCraftServer().getVectorReflectionRuntime() : null;
    }

    private void requireServerThread() {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Vector reflection state belongs to its owning server thread");
        }
    }

    private static void maintainSurvivalDefense(ServerPlayer player, Anchor anchor) {
        if (anchor.survivalDefense == null || !anchor.survivalDefense.isActive()) {
            anchor.survivalDefense = SurvivalDefense.acquire(
                    player,
                    SurvivalDefenseProfile.absolute(1.0f)
            );
        }
        SurvivalDefense.repairNow(player);
    }

    private static void closeSurvivalDefense(@Nullable Anchor anchor) {
        if (anchor == null || anchor.survivalDefense == null) return;
        anchor.survivalDefense.close();
        anchor.survivalDefense = null;
    }

    private static void maintainTemporalImmunity(ServerPlayer player, Anchor anchor) {
        if (!VectorReflection.Server.isActive(player)) {
            closeTemporalImmunity(anchor);
            return;
        }
        if (anchor.temporalImmunity != null && anchor.temporalImmunity.isActive()) return;
        anchor.temporalImmunity = TemporalApi.get(player)
                .acquireTimeControlImmunity(player);
    }

    private static void closeTemporalImmunity(@Nullable Anchor anchor) {
        if (anchor == null || anchor.temporalImmunity == null) return;
        anchor.temporalImmunity.close();
        anchor.temporalImmunity = null;
    }

    private static void sanitize(ServerPlayer player, Anchor anchor) {
        if (player.isRemoved()) {
            player.revive();
            anchor.observerRebuildRequested = true;
        }
        player.setTicksFrozen(0);
        player.setInvisible(player.hasEffect(MobEffects.INVISIBILITY)
                && !VectorReflection.Server.shouldPreventInvisibility(player));
        player.clearFire();
        if (player.getAirSupply() < player.getMaxAirSupply()) {
            player.setAirSupply(player.getMaxAirSupply());
        }

        var position = player.position();
        if (finite(position)) {
            anchor.lastSafePosition = position;
        } else if (anchor.lastSafePosition != null) {
            EntityMotionGuard.runInternalCorrection(
                    player,
                    () -> player.snapTo(anchor.lastSafePosition)
            );
            anchor.observerRebuildRequested = true;
        }
    }

    private static void recoverLevelRegistration(ServerPlayer player, Anchor anchor) {
        var level = player.level();
        var registered = level.getEntity(player.getUUID());
        if (registered == null) {
            try {
                player.revive();
                level.players().removeIf(candidate -> candidate == player);
                level.addDuringTeleport(player);
                anchor.observerRebuildRequested = true;
            } catch (Throwable error) {
                logRecoveryFailure(player, "level registration", error, anchor);
            }
        } else if (registered != player) {
            logRecoveryFailure(player, "duplicate UUID registration", null, anchor);
        }

        if (!level.getChunkSource().hasEntityWithId(player.getId())) {
            anchor.observerRebuildRequested = true;
        }
    }

    private static void rebuildObserversIfRequested(ServerPlayer player, Anchor anchor) {
        if (!anchor.observerRebuildRequested) return;
        var level = player.level();
        var registered = level.getEntity(player.getUUID());
        var registeredAsPlayer = registered == player;
        var conflictingRegistration = registered != null && !registeredAsPlayer;
        var chunkTracked = level.getChunkSource().hasEntityWithId(player.getId());
        if (!shouldRebuildObservers(
                player.isRemoved(), registeredAsPlayer, conflictingRegistration, chunkTracked)) {
            // A canceled kill/remove attempt must never churn an otherwise healthy tracker. This
            // final guard also makes stale repair requests harmless.
            anchor.observerRebuildRequested = false;
            return;
        }
        var now = player.level().getGameTime();
        if (now - anchor.lastObserverRebuildTick < OBSERVER_REBUILD_COOLDOWN) return;

        try {
            var chunkSource = player.level().getChunkSource();
            if (chunkSource.hasEntityWithId(player.getId())) chunkSource.removeEntity(player);
            chunkSource.addEntity(player);
            chunkSource.move(player);
            anchor.observerRebuildRequested = false;
            anchor.lastObserverRebuildTick = now;
        } catch (Throwable error) {
            logRecoveryFailure(player, "observer reconstruction", error, anchor);
        }
    }

    static boolean shouldRebuildObservers(boolean removed, boolean registeredAsPlayer,
                                          boolean conflictingRegistration, boolean chunkTracked) {
        if (conflictingRegistration) return false;
        return removed || !registeredAsPlayer || !chunkTracked;
    }

    private static void logRecoveryFailure(ServerPlayer player, String operation,
                                           @Nullable Throwable error, Anchor anchor) {
        var now = System.nanoTime();
        if (now - anchor.lastFailureLogNanos < 5_000_000_000L) return;
        anchor.lastFailureLogNanos = now;
        if (error == null) {
            LOGGER.warn("Vector Reflection could not repair {} for {}",
                    operation, player.getGameProfile().name());
        } else {
            LOGGER.warn("Vector Reflection failed to repair {} for {}",
                    operation, player.getGameProfile().name(), error);
        }
    }

    private static boolean finite(@Nullable Vec3 value) {
        return value != null && Double.isFinite(value.x) && Double.isFinite(value.y)
                && Double.isFinite(value.z);
    }

    private static boolean isAcademyStateCaller(String entryMethod) {
        var caller = CallerAuthority.after(VectorReflectionRuntime.class, entryMethod);
        if (caller.isAcademy()) return true;
        CallerAuthority.rejected("vector reflection " + entryMethod, caller);
        return false;
    }

    private static final class Anchor {
        private volatile WeakReference<ServerPlayer> player;
        private volatile Vec3 lastSafePosition;
        private volatile boolean observerRebuildRequested;
        private volatile long lastObserverRebuildTick = Long.MIN_VALUE / 2L;
        private volatile long lastFailureLogNanos;
        private @Nullable SurvivalDefenseLease survivalDefense;
        private @Nullable TemporalImmunityLease temporalImmunity;

        private Anchor(ServerPlayer player) {
            this.player = new WeakReference<>(player);
            lastSafePosition = finite(player.position()) ? player.position() : Vec3.ZERO;
        }
    }
}
