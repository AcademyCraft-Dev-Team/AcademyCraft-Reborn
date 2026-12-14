package org.academy.internal.server.time;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.vector.EffectOperation;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.HostileProjectiles;
import org.academy.api.server.ability.HostileTargets;
import org.academy.api.server.ability.accelerator.VectorTimeEffects;
import org.academy.api.server.ability.spatial.SpatialTransferProtection;
import org.academy.api.server.ability.vector.VectorOperationService;
import org.academy.api.server.team.TeamRelations;
import org.academy.api.server.time.*;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorAttackAttributionResolver;
import org.academy.internal.common.ability.aeromanip.targeting.AeromanipTargeting;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.teleport.effect.TeleportCompletedEvent;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.damagesource.PvpSetting;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Owns only vector-skill claims. Other time sources remain independently composable. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class VectorTimeRuntime {
    private static final Map<MinecraftServer, State> SERVERS = new IdentityHashMap<>();
    private static final Set<TemporalChannel> CHANNELS = Set.of(
            TemporalChannel.ENTITY, TemporalChannel.ACADEMY_SCHEDULER, TemporalChannel.CLIENT_VISUAL);
    private static final int MAX_STASIS_TARGETS = 12;
    private static final int RADIUS = 5;

    private VectorTimeRuntime() {}

    private static final class State {
        final VectorTimeClaims claims = new VectorTimeClaims();
        final Set<Session> sessions = new HashSet<>();
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        var state = SERVERS.get(event.getServer());
        if (state == null) return;
        int now = event.getServer().getTickCount();
        if (now % 60 == 0) state.claims.prune(now);
        // A failed caller must never strand a frozen target. Allow either event ordering.
        for (var session : List.copyOf(state.sessions)) {
            if (now - session.lastTick > 1) session.stop();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTeleport(EntityTeleportEvent event) {
        interruptRecording(event.getEntity());
    }

    @SubscribeEvent
    public static void onTransfer(TeleportCompletedEvent event) {
        interruptRecording(event.entity());
    }

    private static void interruptRecording(Entity entity) {
        if (!(entity.level() instanceof ServerLevel level)) return;
        var state = SERVERS.get(level.getServer());
        if (state == null) return;
        for (var session : state.sessions) {
            if (session instanceof VectorMotionRecording recording && recording.target == entity) {
                recording.teleportAttempted = true;
            }
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        var state = SERVERS.remove(event.getServer());
        if (state != null) List.copyOf(state.sessions).forEach(Session::stop);
    }

    public static AbilityExecutionHandle rate(AbilityActorContext context, Entity target, double scale, int ticks) {
        var actor = actor(context);
        if (target == null || ticks < 1 || ticks > (scale == 0 ? 40 : 60)
                || scale != 0 && scale != 0.5 && scale != 1.5) {
            throw new IllegalArgumentException("Invalid vector rate or duration");
        }
        var session = new Rate(actor, target, scale, duration(ticks, target instanceof Player && target != actor, scale == 0));
        if (actor.distanceToSqr(target) > 24 * 24 || !session.allowed()) {
            throw new IllegalArgumentException("Target cannot receive this rate");
        }
        session.field = session.acquire(target, scale);
        return session.start();
    }

    public static AbilityExecutionHandle stasis(AbilityActorContext context, Vec3 center, int ticks) {
        var actor = actor(context);
        var level = context.level();
        if (ticks < 1 || ticks > 30 || center == null || !Double.isFinite(center.lengthSqr())
                || actor.getEyePosition().distanceToSqr(center) > 16 * 16 + 1.0e-6
                || !ProgramProjection.loadedArea(level, new AABB(actor.getEyePosition(), center))
                || !permitted(level, actor, BlockPos.containing(center))) {
            throw new IllegalArgumentException("Invalid stasis volume");
        }
        var hit = level.clipIncludingBorder(new ClipContext(actor.getEyePosition(), center, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, actor));
        if (hit.getType() != HitResult.Type.MISS && hit.getLocation().distanceToSqr(center) > 1.0e-6) {
            throw new IllegalArgumentException("Stasis center is occluded");
        }
        var session = new Stasis(actor, center, ticks);
        session.start();
        session.tick();
        return session;
    }

    public static boolean ownsStasis(AbilityExecutionHandle handle, Entity target) {
        if (!(handle instanceof Stasis session)) return false;
        session.checkThread();
        var field = session.active.get(target);
        return !session.stopped && field != null && field.lease.isActive();
    }

    /** Instant hostile translations and the longer time effects share one control cooldown. */
    public static boolean canTranslateMob(ServerLevel level, LivingEntity target) {
        var server = level.getServer();
        var state = SERVERS.get(server);
        var time = TemporalApi.get(server);
        return (state == null || state.claims.available(target.getUUID(), true, server.getTickCount()))
                && !time.isImmune(target, TemporalPauseSource.ACADEMY_PAUSE)
                && !time.isRateImmune(target, TemporalPauseSource.ACADEMY_PAUSE)
                && time.effectiveScale(target, TemporalChannel.ENTITY) > 0;
    }

    public static boolean translateMob(ServerLevel level, LivingEntity target, BooleanSupplier movement) {
        var server = level.getServer();
        if (!canTranslateMob(level, target)) return false;
        var claims = SERVERS.computeIfAbsent(server, _ -> new State()).claims;
        return claims.instant(target.getUUID(), server.getTickCount(), movement);
    }

    /** The caller must verify that the swept area is already loaded. */
    public static double travelFraction(ServerLevel level, LivingEntity target, AABB body, Vec3 delta) {
        var swept = body.expandTowards(delta);
        double fraction = 1;
        for (var shape : level.getBlockCollisions(target, swept)) {
            for (var box : shape.toAabbs()) fraction = Math.min(fraction, VectorMotionPath.fraction(body, delta, box));
        }
        for (var shape : level.getEntityCollisions(target, swept)) {
            for (var box : shape.toAabbs()) fraction = Math.min(fraction, VectorMotionPath.fraction(body, delta, box));
        }
        return fraction;
    }

    public static VectorTimeEffects.Recording record(AbilityActorContext context, LivingEntity target, boolean redirect) {
        var actor = actor(context);
        if (target == null || actor.distanceToSqr(target) > 24 * 24) {
            throw new IllegalArgumentException("Out of recording range");
        }
        var session = new VectorMotionRecording(actor, target, redirect);
        session.start();
        return session;
    }

    private static LivingEntity actor(AbilityActorContext context) {
        if (context == null) throw new IllegalArgumentException("Missing actor");
        var level = context.level();
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Server thread required");
        if (!present(level, context.subject())) throw new IllegalStateException("Caster unavailable");
        return context.subject();
    }

    private static boolean present(ServerLevel level, Entity entity) {
        return entity.level() == level && entity.isAlive() && !entity.isRemoved() && !entity.isSpectator()
                && (!(entity instanceof ServerPlayer player) || !player.hasDisconnected())
                && level.getEntity(entity.getUUID()) == entity && level.isPositionEntityTicking(entity.blockPosition());
    }

    static boolean permitted(ServerLevel level, LivingEntity actor, BlockPos pos) {
        return level.isPositionEntityTicking(pos) && !StructureBackendRouter.privateBlockPosition(level, pos)
                && actor.mayInteract(level, pos) && level.mayInteract(actor, pos);
    }

    static int duration(int requested, boolean opposingPlayer, boolean hard) {
        return opposingPlayer ? Math.min(requested, hard ? 10 : 20) : requested;
    }

    abstract static class Session implements AbilityExecutionHandle {
        final LivingEntity actor;
        final ServerLevel level;
        final MinecraftServer server;
        final TemporalService time;
        final VectorTimeClaims claims;
        final int started;
        private final State state;
        private int lastTick;
        boolean stopped;

        Session(LivingEntity actor) {
            this.actor = actor;
            level = (ServerLevel) actor.level();
            server = level.getServer();
            time = TemporalApi.get(server);
            state = SERVERS.computeIfAbsent(server, _ -> new State());
            claims = state.claims;
            started = lastTick = server.getTickCount();
        }

        final Session start() {
            state.sessions.add(this);
            return this;
        }

        final int now() {
            return server.getTickCount();
        }

        final void checkThread() {
            if (!server.isSameThread()) throw new IllegalStateException("Server thread required");
        }

        final boolean current() {
            return !stopped && server.getLevel(level.dimension()) == level && present(level, actor);
        }

        final boolean eligible(Entity target, boolean hard) {
            return present(level, target) && !target.isPassenger() && !target.isVehicle()
                    && !AeromanipTargeting.isBoss(target)
                    && !time.isRateImmune(target, TemporalPauseSource.ACADEMY_PAUSE)
                    && (!hard || !time.isImmune(target, TemporalPauseSource.ACADEMY_PAUSE))
                    && !SpatialTransferProtection.isTeleportBlocked(actor, target);
        }

        final boolean hostile(LivingEntity target) {
            if (actor == target || !target.isAlive() || target.level() != level || target.isSpectator()
                    || TeamRelations.areAllied(actor, target) || TeamRelations.areAllied(target, actor)) return false;
            if (target instanceof Player other) {
                return !other.isCreative() && (actor instanceof ServerPlayer player
                        ? player.canHarmPlayer(other) && PvpSetting.protectionReason(player, other) == PvpSetting.ProtectionReason.NONE
                        : HostileTargets.isHostile(actor, target));
            }
            if (actor instanceof Player player && FriendlyFireSetting.shouldPrevent(player, target)) return false;
            return HostileTargets.isHostile(actor, target);
        }

        final boolean canStart(Entity entity, double scale) {
            if (!claims.available(entity.getUUID(), scale == 0, now())) return false;
            double before = time.effectiveScale(entity, TemporalChannel.ENTITY);
            return before > 0 && (scale < 1 || before < TemporalScale.DEFAULT_MAX_SCALE);
        }

        final Field acquire(Entity entity, double scale) {
            if (!canStart(entity, scale)) throw new IllegalStateException("Target already under temporal control");
            double before = time.effectiveScale(entity, TemporalChannel.ENTITY);
            var field = time.acquireField(TemporalField.scale(TemporalScope.entities(Set.of(entity.getUUID())), CHANNELS, scale));
            try {
                double after = time.effectiveScale(entity, TemporalChannel.ENTITY);
                if (scale == 0 ? after != 0 : scale > 1 ? after <= before : after >= before) {
                    throw new IllegalStateException("No effective change to target rate");
                }
                return new Field(field, claims.acquire(entity.getUUID(), scale == 0, now()), now());
            } catch (RuntimeException failure) {
                field.close();
                throw failure;
            }
        }

        @Override public final boolean tick() {
            checkThread();
            if (stopped) return false;
            lastTick = now();
            boolean keep = false;
            try {
                keep = current() && advance();
                return keep;
            } finally {
                if (!keep) stop();
            }
        }

        @Override public final void stop() {
            checkThread();
            if (stopped) return;
            stopped = true;
            state.sessions.remove(this);
            release();
        }

        abstract boolean advance();
        abstract void release();
    }

    private record Field(TemporalFieldLease lease, VectorTimeClaims.Claim claim, int entered) {
        void close(int now) {
            try {
                if (lease.isActive()) lease.close();
            } finally {
                claim.release(now);
            }
        }
    }

    private static final class Rate extends Session {
        private final Entity target;
        private final double scale;
        private final int ticks;
        private Field field;

        Rate(LivingEntity actor, Entity target, double scale, int ticks) {
            super(actor);
            this.target = target;
            this.scale = scale;
            this.ticks = ticks;
        }

        boolean allowed() {
            if (!eligible(target, scale == 0)) return false;
            if (scale == 0.5) return target instanceof LivingEntity living && hostile(living);
            if (target == actor) return scale == 1.5;
            return target instanceof Projectile projectile && projectile.getOwner() == actor
                    && actor.getUUID().equals(VectorAttackAttributionResolver.originalProjectileOwnerId(projectile))
                    && VectorOperationService.describe(projectile).supports(EffectOperation.CONTROL_EXISTING);
        }

        @Override boolean advance() {
            return now() - started < ticks && field.lease.isActive() && allowed();
        }

        @Override void release() {
            field.close(now());
        }
    }

    private static final class Stasis extends Session {
        private final Vec3 center;
        private final int ticks;
        private final Map<Entity, Field> active = new IdentityHashMap<>();

        Stasis(LivingEntity actor, Vec3 center, int ticks) {
            super(actor);
            this.center = center;
            this.ticks = ticks;
        }

        private boolean inside(Entity target) {
            if (target == actor || target.position().distanceToSqr(center) > RADIUS * RADIUS
                    || !eligible(target, true)) return false;
            if (target instanceof LivingEntity living) return hostile(living);
            if (!(target instanceof Projectile projectile)) return false;
            if (projectile.getOwner() == actor) return true;
            if (projectile.getOwner() instanceof LivingEntity owner) return hostile(owner);
            return HostileProjectiles.isThreatTo(actor, projectile);
        }

        @Override boolean advance() {
            if (now() - started >= ticks || !permitted(level, actor, BlockPos.containing(center))) return false;
            active.entrySet().removeIf(entry -> {
                var target = entry.getKey();
                var field = entry.getValue();
                if (field.lease.isActive() && now() - field.entered < duration(ticks, target instanceof Player, true)
                        && inside(target)) return false;
                field.close(now());
                return true;
            });
            if (active.size() >= MAX_STASIS_TARGETS) return true;
            var candidates = level.getEntities((Entity) null, new AABB(center, center).inflate(RADIUS),
                    target -> (target instanceof LivingEntity || target instanceof Projectile)
                            && !active.containsKey(target) && inside(target) && canStart(target, 0));
            candidates.sort(Comparator.comparingDouble(target -> target.position().distanceToSqr(center)));
            for (var target : candidates) {
                if (active.size() >= MAX_STASIS_TARGETS) break;
                active.put(target, acquire(target, 0));
            }
            return true;
        }

        @Override void release() {
            active.values().forEach(field -> field.close(now()));
            active.clear();
        }
    }
}
