package org.academy.internal.common.ability.accelerator.skills.lv5.wing;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.WhiteWingAction;
import org.academy.api.common.ability.WingControlIntent;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.structure.StructureQueries;
import org.academy.api.server.ability.*;
import org.academy.api.server.team.TeamRelations;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

/** One admission/payment/cooldown path for player input, programs and non-player actors. */
public final class WhiteWingActionsRuntime {
    private static final AtomicLong EPOCH = new AtomicLong();
    private static final Map<LivingEntity, Session> SESSIONS = new IdentityHashMap<>();
    private static final Map<UUID, EnumMap<WhiteWingAction, Long>> COOLDOWNS = new HashMap<>();
    private WhiteWingActionsRuntime() {}

    private static final class Session {
        final ServerLevel level;
        final long epoch = EPOCH.incrementAndGet();
        long sequence;
        long controlSequence = -1;
        final WingFlightService.Session flight;
        @Nullable AbilityExecutionHandle running;
        AbilityResourceAccount.@Nullable Debit debit;
        @Nullable WhiteWingAction action;
        @Nullable LivingEntity ally;
        double allyRange = 8;
        Vec3 start = Vec3.ZERO, end = Vec3.ZERO;
        int blade = -1;
        Session(LivingEntity entity) {
            level = (ServerLevel) entity.level();
            AbilityActorContext actor;
            if (entity instanceof ServerPlayer player) actor = context(player);
            else {
                var state = EntityAbilityService.inspect(entity).orElseThrow();
                actor = new AbilityActorContext(entity, Skills.WHITE_WING.get(), state.profile().abilityPower(),
                        state.profile().damageMultiplier(), state.milestone(Skills.WHITE_WING.get().getKey()), state.cp());
            }
            flight = WingFlightService.start(actor, Skills.WHITE_WING.get().getKey(), 1, 1);
        }
    }

    public static boolean active(LivingEntity subject) {
        if (!subject.isAlive() || subject.isRemoved() || subject.isSpectator() || subject.isPassenger()) return false;
        if (org.academy.internal.common.world.damagesource.CategoryDamageRuntime.electricalInterruptionTicks(subject) > 0)
            return false;
        if (subject instanceof ServerPlayer player) return !player.hasDisconnected() && WhiteWing.Server.isActive(player)
                && AbilitySystemServer.getSystem(player).getPlayerStatus(player.getUUID()) != AbilityData.Status.OVERLOAD;
        var state = EntityAbilityService.inspect(subject).orElse(null);
        return state != null && state.enabled(Skills.WHITE_WING.get().getKey()) && EntityAbilityService.canAct(subject)
                && SkillTuning.isSkillEnabled(EntityAbilityService.config(subject), Skills.WHITE_WING.get())
                && EntityAbilityService.isRunning(subject, Skills.WHITE_WING.get().getKey());
    }

    public static AbilityActorContext context(ServerPlayer player) {
        var skill = Skills.WHITE_WING.get();
        return AbilityActorContext.of(player, skill, AbilitySystemServer.resourceAccount(player, skill));
    }

    /** Skill dispatch derives power, proficiency and payment from server state, never a supplied quote. */
    private static @Nullable AbilityActorContext authoritative(AbilityActorContext requested) {
        if (requested.skill() != Skills.WHITE_WING.get() || !requested.level().getServer().isSameThread()) return null;
        if (requested.subject() instanceof ServerPlayer player) return context(player);
        var subject = requested.subject();
        var state = EntityAbilityService.inspect(subject).orElse(null);
        return state == null ? null : new AbilityActorContext(subject, Skills.WHITE_WING.get(), state.profile().abilityPower(),
                state.profile().damageMultiplier(), state.milestone(Skills.WHITE_WING.get().getKey()), state.cp());
    }

    public static void activate(LivingEntity subject) {
        var old = SESSIONS.get(subject);
        if (old != null && old.level == subject.level()) return;
        stop(subject);
        var session = new Session(subject);
        SESSIONS.put(subject, session);
        publish(subject, session, true, 0);
    }

    public static boolean isGuarding(LivingEntity subject) {
        var session = SESSIONS.get(subject);
        return session != null && session.action == WhiteWingAction.GUARD;
    }

    public static boolean isDashing(LivingEntity subject) {
        var session = SESSIONS.get(subject);
        return session != null && session.action == WhiteWingAction.DASH;
    }

    public static void control(LivingEntity subject, long epoch, long sequence, WingControlIntent input) {
        var session = SESSIONS.get(subject);
        if (session != null && session.epoch == epoch && sequence > session.controlSequence && active(subject)) {
            session.controlSequence = sequence;
            session.flight.accept(input);
        }
    }

    public static long epoch(LivingEntity subject) {
        var session = SESSIONS.get(subject);
        return session == null ? -1 : session.epoch;
    }

    public static boolean maySupport(LivingEntity subject, LivingEntity target) {
        return target.isAlive() && !target.isRemoved() && !target.isSpectator()
                && subject.level() == target.level() && (subject == target
                || (subject instanceof ServerPlayer ? TeamRelations.areAllied(subject, target)
                || TeamRelations.areAllied(target, subject) : EntityAbilityService.maySupport(subject, target)));
    }

    public static @Nullable LivingEntity aimedAlly(ServerPlayer player) {
        double range = Skills.WHITE_WING.get().hasProficiencyMilestone(player, 2) ? 12 : 8;
        var start = player.getEyePosition();
        var end = WorldBlockTargets.clip(player, start, start.add(player.getLookAngle().scale(range)),
                ClipContext.Block.COLLIDER).position();
        LivingEntity selected = null;
        double nearest = start.distanceToSqr(end);
        for (var target : player.level().getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().expandTowards(end.subtract(start)).inflate(1),
                entity -> entity != player && maySupport(player, entity))) {
            var hit = target.getBoundingBox().inflate(.3).clip(start, end);
            if (hit.isPresent() && start.distanceToSqr(hit.get()) <= nearest) {
                nearest = start.distanceToSqr(hit.get()); selected = target;
            }
        }
        return selected;
    }

    public static AbilityCastResult check(AbilityActorContext requestedActor, WhiteWingAction action,
                                          @Nullable LivingEntity ally, float programMultiplier) {
        var actor = authoritative(requestedActor);
        if (actor == null) return AbilityCastResult.INACTIVE;
        var subject = actor.subject();
        if (!actor.level().getServer().isSameThread() || actor.skill() != Skills.WHITE_WING.get()
                || !active(subject) || subject.isPassenger()
                || !Float.isFinite(programMultiplier) || programMultiplier <= 0) return AbilityCastResult.INACTIVE;
        var session = SESSIONS.get(subject);
        if (session != null && session.running != null && session.action != WhiteWingAction.GUARD)
            return AbilityCastResult.BUSY;
        if (COOLDOWNS.getOrDefault(subject.getUUID(), new EnumMap<>(WhiteWingAction.class))
                .getOrDefault(action, 0L) > actor.level().getGameTime()) return AbilityCastResult.COOLDOWN;
        if (action == WhiteWingAction.GUARD && ally != null) {
            double range = actor.milestone() >= 2 ? 12 : 8;
            if (!maySupport(subject, ally) || subject.distanceToSqr(ally) > range * range)
                return AbilityCastResult.INVALID_TARGET;
            if (!StructureQueries.clearSightline(actor.level(), subject.getEyePosition(), ally.getBoundingBox().getCenter()))
                return AbilityCastResult.BLOCKED;
        }
        return actor.resource().current() + 1e-6 < actionCost(actor, action, programMultiplier)
                ? AbilityCastResult.INSUFFICIENT_CP : AbilityCastResult.ACCEPTED;
    }

    private static double actionCost(AbilityActorContext actor, WhiteWingAction action, float multiplier) {
        var skill = Skills.WHITE_WING.get();
        var subject = actor.subject();
        double tuning = subject instanceof ServerPlayer player
                ? SkillTuning.costMultiplier(player, skill)
                * AbilitySystemServer.getSystem(player).getPlayerCalculationIntensity(player.getUUID())
                : SkillTuning.costMultiplier(EntityAbilityService.config(subject), skill);
        return action.cost * tuning * multiplier;
    }

    /** Returns a cancellable lease. Cancel before the first tick refunds precisely this action's reservation. */
    public static @Nullable AbilityExecutionHandle tryAction(AbilityActorContext requestedActor, WhiteWingAction action,
            @Nullable LivingEntity ally, Predicate<LivingEntity> hostile, float programMultiplier) {
        var actor = authoritative(requestedActor);
        if (actor == null) return null;
        if (check(actor, action, ally, programMultiplier) != AbilityCastResult.ACCEPTED) return null;
        var debit = actor.resource().debit(actionCost(actor, action, programMultiplier));
        if (debit == null) return null;
        var subject = actor.subject();
        activate(subject);
        var session = SESSIONS.get(subject);
        stopAction(session);
        session.action = action;
        session.ally = action == WhiteWingAction.GUARD ? ally : null;
        session.allyRange = actor.milestone() >= 2 ? 12 : 8;
        session.start = subject.getEyePosition(); session.end = session.start; session.blade = -1;
        session.debit = debit;
        try {
            session.running = switch (action) {
                case SWEEP -> VectorWingActions.slash(actor, hostile, segment -> segment(subject, session, segment));
                case DASH -> VectorWingActions.dash(actor, hostile, segment -> segment(subject, session, segment));
                case GUARD -> VectorGuardActions.protect(actor, ally, target -> maySupport(subject, target),
                        (context, projectile, request) -> active(subject) && isGuarding(subject),
                        impact -> {
                            if (SESSIONS.get(subject) != session || session.action != WhiteWingAction.GUARD) return;
                            session.start = impact.position(); session.end = session.start;
                            publish(subject, session, true, impact.resolution().absorbed() > 0
                                    ? (float) impact.resolution().absorbed() : .5f);
                        });
            };
        } catch (RuntimeException failure) {
            stopAction(session); throw failure;
        }
        long deadline = actor.level().getGameTime() + action.cooldown;
        COOLDOWNS.values().removeIf(cooldowns -> cooldowns.values().stream().allMatch(end -> end <= actor.level().getGameTime()));
        COOLDOWNS.computeIfAbsent(subject.getUUID(), ignored -> new EnumMap<>(WhiteWingAction.class)).put(action, deadline);
        var owned = session.running;
        publish(subject, session, true, 0);
        if (subject instanceof ServerPlayer player) Skills.WHITE_WING.get().reportTrigger(player);
        return new AbilityExecutionHandle() {
            public boolean tick() { return SESSIONS.get(subject) == session && session.running == owned; }
            public void stop() {
                if (SESSIONS.get(subject) != session || session.running != owned) return;
                boolean pending = session.debit != null;
                stopAction(session);
                if (pending) COOLDOWNS.get(subject.getUUID()).remove(action, deadline);
                publish(subject, session, true, 0);
            }
        };
    }

    public static @Nullable AbilityExecutionHandle tryAction(ServerPlayer player, WhiteWingAction action,
                                                            @Nullable LivingEntity ally, float multiplier) {
        return tryAction(context(player), action, ally, target -> target != player && target.isAlive()
                && !CtaFriendlyFireWhitelist.shouldProtect(player, target), multiplier);
    }

    private static void segment(LivingEntity subject, Session session, VectorWingActions.BladeSegment segment) {
        if (SESSIONS.get(subject) != session) return;
        session.start = segment.start(); session.end = segment.end(); session.blade = segment.blade();
        publish(subject, session, true, segment.blocked() ? .5f : 0);
    }

    public static void tick(LivingEntity subject) {
        if (!active(subject)) { stop(subject); return; }
        activate(subject);
        var session = SESSIONS.get(subject);
        if (!isDashing(subject)) session.flight.tick();
        if (subject instanceof ServerPlayer player) {
            var input = session.flight.input();
            org.academy.internal.common.ability.accelerator.flight.WingFlightPose.sync(player,
                    isDashing(subject) || input.has(WingControlIntent.BOOST)
                            ? org.academy.internal.common.ability.accelerator.flight.WingFlightPose.Pose.FAST
                            : input.buttons() != 0 ? org.academy.internal.common.ability.accelerator.flight.WingFlightPose.Pose.SLOW
                            : org.academy.internal.common.ability.accelerator.flight.WingFlightPose.coastingPose(player));
        }
        if (isGuarding(subject)) {
            var motion = subject.getDeltaMovement();
            if (motion.lengthSqr() > .35 * .35) subject.setDeltaMovement(motion.normalize().scale(.35));
        }
        if (session.running != null) {
            if (session.debit != null) { session.debit.commit(); session.debit = null; }
            // CP commit can synchronously overload the caster and revoke this exact session.
            if (SESSIONS.get(subject) != session || session.running == null || !active(subject)) {
                if (SESSIONS.get(subject) == session) stop(subject);
                return;
            }
            var running = session.running;
            boolean continuing = running.tick();
            // An interception can consume the final CP and revoke this action inside tick().
            if (SESSIONS.get(subject) != session || session.running != running) return;
            if (!continuing) { stopAction(session); publish(subject, session, true, 0); }
        }
        if (subject.tickCount % 10 == 0) publish(subject, session, true, 0);
    }

    private static void stopAction(Session session) {
        try {
            if (session.running != null) session.running.stop();
        } finally {
            try { if (session.debit != null) session.debit.rollback(); }
            finally { session.running = null; session.debit = null; session.action = null; session.ally = null; session.blade = -1; }
        }
    }

    public static void stop(LivingEntity subject) {
        var session = SESSIONS.remove(subject);
        if (session == null) return;
        try { stopAction(session); }
        finally { session.flight.stop(); publish(subject, session, false, 0); }
    }

    public static void clear() {
        for (var subject : java.util.List.copyOf(SESSIONS.keySet())) stop(subject);
        COOLDOWNS.clear();
    }

    public static void sendSnapshot(ServerPlayer observer, LivingEntity subject) {
        var session = SESSIONS.get(subject);
        if (session != null) MisakaNetworkServer.send(observer, packet(subject, session, true, 0));
    }

    private static WhiteWingStatePacket packet(LivingEntity subject, Session session, boolean active, float impact) {
        var ally = session.ally;
        int allyId = ally != null && maySupport(subject, ally)
                && subject.distanceToSqr(ally) <= session.allyRange * session.allyRange ? ally.getId() : -1;
        return new WhiteWingStatePacket(new WhiteWingStatePacket.State(subject.getId(), subject.getUUID(), session.epoch,
                ++session.sequence, session.level.getGameTime(), active,
                session.action == null ? -1 : session.action.ordinal(), allyId,
                session.start, session.end, session.blade, impact));
    }

    private static void publish(LivingEntity subject, Session session, boolean active, float impact) {
        if (active && SESSIONS.get(subject) != session) return;
        var packet = packet(subject, session, active, impact);
        for (var observer : session.level.players()) if (observer == subject || observer.distanceToSqr(subject) <= 128 * 128)
            MisakaNetworkServer.send(observer, packet);
    }
}
