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
import org.academy.api.common.ability.vector.EffectOperation;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.accelerator.VectorTimeEffects;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.ability.vector.VectorOperationService;
import org.academy.api.server.time.*;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorAttackAttributionResolver;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileRedirects;
import org.academy.internal.common.ability.aeromanip.targeting.AeromanipTargeting;
import org.academy.internal.common.ability.teleport.effect.TeleportCompletedEvent;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.server.ability.HostileProjectiles;
import org.academy.internal.server.ability.HostileTargets;
import org.academy.internal.server.team.TeamRelations;
import org.jspecify.annotations.Nullable;
import java.util.*;
import java.util.function.BooleanSupplier;

@EventBusSubscriber
public final class VectorTimeRuntime {
    private static final Map<MinecraftServer, State> SERVERS = new IdentityHashMap<>();
    private static final Set<TemporalChannel> CHANNELS = Set.of(
            TemporalChannel.ENTITY, TemporalChannel.ACADEMY_SCHEDULER, TemporalChannel.CLIENT_VISUAL);
    private static final int MAX_STASIS_TARGETS = 12;
    private static final int RADIUS = 5;

    private VectorTimeRuntime() {
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        var state = SERVERS.get(event.getServer());
        if (state == null) return;
        int now = event.getServer().getTickCount();
        if (now % 60 == 0) state.claims.prune(now);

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

    static boolean validRate(double scale, int ticks) {
        return ticks >= 1 && (scale == 0 ? ticks <= 40 : (scale == 0.5 || scale == 1.5) && ticks <= 60);
    }

    private static Rate prepareRate(AbilityActorContext context, Entity target, double scale, int ticks, boolean preview) {
        var actor = actor(context);
        if (target == null || !validRate(scale, ticks)) {
            throw new IllegalArgumentException("Invalid vector rate or duration");
        }
        var session = new Rate(actor, target, scale,
                duration(ticks, target instanceof Player && target != actor, scale == 0), preview);
        if (outOfRange(actor, target, session.binding) || !session.allowed()) {
            throw new IllegalArgumentException("Target cannot receive this rate");
        }
        return session;
    }

    public static boolean canApplyLocalRate(AbilityActorContext context, Entity target, double scale, int ticks) {
        try {
            return prepareRate(context, target, scale, ticks, true).canStart(target, scale);
        } catch (IllegalArgumentException | IllegalStateException denied) {
            return false;
        }
    }

    public static AbilityExecutionHandle rate(AbilityActorContext context, Entity target, double scale, int ticks) {
        var session = prepareRate(context, target, scale, ticks, false);
        session.field = session.acquire(target, scale);
        return session.start();
    }

    static boolean validCenter(Vec3 eye, @Nullable Vec3 center, int ticks) {
        return ticks >= 1 && ticks <= 30 && center != null && eye.distanceToSqr(center) <= 16 * 16 + 1.0e-6;
    }

    private static Stasis prepareStasis(AbilityActorContext context, Vec3 center, int ticks, boolean preview) {
        var actor = actor(context);
        var binding = PrecisionTarget.current(actor);
        var level = binding == null ? context.level() : binding.level();
        var eye = binding == null ? actor.getEyePosition() : center;
        if (!validCenter(eye, center, ticks)
                || binding != null && (!binding.valid() || !binding.permits(center))
                || !VectorTimeRuntime.loadedArea(level, new AABB(eye, center).inflate(.01))
                || !permitted(level, actor, BlockPos.containing(center))) {
            throw new IllegalArgumentException("Invalid stasis volume");
        }
        if (binding != null) return new Stasis(actor, center, ticks, preview);
        var hit = level.clip(new ClipContext(eye, center, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, actor));
        if (hit.getType() != HitResult.Type.MISS && hit.getLocation().distanceToSqr(center) > 1.0e-6) {
            throw new IllegalArgumentException("Stasis center is occluded");
        }
        return new Stasis(actor, center, ticks, preview);
    }

    public static boolean canStasis(AbilityActorContext context, Vec3 center, int ticks) {
        try {
            prepareStasis(context, center, ticks, true);
            return true;
        } catch (IllegalArgumentException | IllegalStateException denied) {
            return false;
        }
    }

    public static AbilityExecutionHandle stasis(AbilityActorContext context, Vec3 center, int ticks) {
        var session = prepareStasis(context, center, ticks, false);
        session.start();
        if (!session.tick()) throw new IllegalStateException("Stasis could not start");
        return session;
    }

    public static boolean ownsStasis(AbilityExecutionHandle handle, Entity target) {
        if (!(handle instanceof Stasis session)) return false;
        session.checkThread();
        var field = session.active.get(target);
        return !session.stopped && field != null && field.lease.isActive();
    }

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
        if (canTranslateMob(level, target)) {
            var claims = SERVERS.computeIfAbsent(server, unused -> new State()).claims;
            return claims.instant(target.getUUID(), server.getTickCount(), movement);
        }
        return false;
    }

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
        if (target == null || outOfRange(actor, target, PrecisionTarget.current(actor))) {
            throw new IllegalArgumentException("Out of recording range");
        }
        var session = new VectorMotionRecording(actor, target, redirect);
        session.start();
        return session;
    }

    private static boolean outOfRange(LivingEntity actor, Entity target, @Nullable PrecisionTarget binding) {
        return !(binding == null ? actor.level() == target.level() && actor.distanceToSqr(target) <= 24 * 24
                : binding.entity() == target && binding.valid());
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

    private static boolean originalFlight(LivingEntity owner, Projectile projectile) {
        var original = VectorAttackAttributionResolver.originalProjectileOwnerId(projectile);
        return projectile.getOwner() == owner && (original == null || original.equals(owner.getUUID()))
                && VectorOperationService.describe(projectile)
                .supports(EffectOperation.CONTROL_EXISTING)
                && !VectorProjectileRedirects.isRedirected(projectile) && projectile.getDeltaMovement().lengthSqr() > 1.0e-8;
    }

    static boolean loadedArea(ServerLevel level, AABB box) {
        return level.hasChunksAt(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ));
    }

    static boolean permitted(ServerLevel level, LivingEntity actor, BlockPos pos) {
        return level.isPositionEntityTicking(pos)
                && !StructureBackendRouter.privateBlockPosition(level, pos)
                && actor.mayInteract(level, pos)
                && (actor instanceof Player player ? level.mayInteract(player, pos) : level.getWorldBorder().isWithinBounds(pos));
    }

    static int duration(int requested, boolean opposingPlayer, boolean hard) {
        return opposingPlayer ? Math.min(requested, hard ? 10 : 20) : requested;
    }

    private static final class State {
        final VectorTimeClaims claims = new VectorTimeClaims();
        final Set<Session> sessions = new HashSet<>();
    }

    abstract static class Session implements AbilityExecutionHandle {
        final LivingEntity actor;
        final @Nullable PrecisionTarget binding;
        final ServerLevel home;
        final ServerLevel level;
        final MinecraftServer server;
        final TemporalService time;
        final VectorTimeClaims claims;
        final int started;
        private final State state;
        boolean stopped;
        private int lastTick;

        Session(LivingEntity actor) {
            this(actor, false);
        }

        Session(LivingEntity actor, boolean preview) {
            this.actor = actor;
            home = (ServerLevel) actor.level();
            binding = PrecisionTarget.current(actor);
            level = binding == null ? home : binding.level();
            server = level.getServer();
            time = TemporalApi.get(server);
            var existing = SERVERS.get(server);
            state = existing == null ? new State() : existing;
            if (!preview && existing == null) SERVERS.put(server, state);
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
            return !stopped && server.getLevel(level.dimension()) == level && present(home, actor)
                    && (binding == null || binding.valid());
        }

        final boolean eligible(Entity target, boolean hard) {
            return present(level, target) && !target.isPassenger() && !target.isVehicle()
                    && !AeromanipTargeting.isBoss(target)
                    && !time.isRateImmune(target, TemporalPauseSource.ACADEMY_PAUSE)
                    && (!hard || !time.isImmune(target, TemporalPauseSource.ACADEMY_PAUSE))
                    && (actor == target || EntityMotionGuard.canApplyMotionFrom(actor, target));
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
            return home == level ? HostileTargets.isHostile(actor, target) : HostileTargets.isDetectable(actor, target);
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

        @Override
        public final boolean tick() {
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

        @Override
        public final void stop() {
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
        private @Nullable Field field;

        Rate(LivingEntity actor, Entity target, double scale, int ticks, boolean preview) {
            super(actor, preview);
            this.target = target;
            this.scale = scale;
            this.ticks = ticks;
        }

        boolean allowed() {
            if (eligible(target, scale == 0) && permitted(level, actor, target.blockPosition())) {
                if (scale == 0.5) return target instanceof LivingEntity living && hostile(living);
                if (target == actor) return scale == 1.5;
                return target instanceof Projectile projectile && originalFlight(actor, projectile);
            }
            return false;
        }

        @Override
        boolean advance() {
            return field != null && now() - started < ticks && field.lease.isActive() && allowed();
        }

        @Override
        void release() {
            if (field != null) field.close(now());
        }
    }

    private static final class Stasis extends Session {
        private final Vec3 center;
        private final int ticks;
        private final Map<Entity, Field> active = new IdentityHashMap<>();

        Stasis(LivingEntity actor, Vec3 center, int ticks, boolean preview) {
            super(actor, preview);
            this.center = center;
            this.ticks = ticks;
        }

        private boolean inside(Entity target) {
            if (target == actor || target.position().distanceToSqr(center) > RADIUS * RADIUS
                    || !eligible(target, true) || !permitted(level, actor, target.blockPosition())) return false;
            if (target instanceof LivingEntity living) return hostile(living);
            if (!(target instanceof Projectile projectile)) return false;
            if (projectile.getOwner() instanceof LivingEntity owner) {
                return originalFlight(owner, projectile) && (owner == actor || hostile(owner));
            }
            return !VectorProjectileRedirects.isRedirected(projectile)
                    && VectorAttackAttributionResolver.originalProjectileOwnerId(projectile) == null
                    && HostileProjectiles.isThreatTo(actor, projectile);
        }

        @Override
        boolean advance() {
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

        @Override
        void release() {
            active.values().forEach(field -> field.close(now()));
            active.clear();
        }
    }
}
