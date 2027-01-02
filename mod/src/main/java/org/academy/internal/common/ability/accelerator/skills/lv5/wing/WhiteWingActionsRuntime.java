package org.academy.internal.common.ability.accelerator.skills.lv5.wing;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.ability.WhiteWingAction;
import org.academy.api.common.ability.WingControlIntent;
import org.academy.api.common.ability.WingPose;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.*;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.ability.vector.VectorOperationAuthority;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.flight.WingFlightMotion;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.damagesource.CategoryDamageRuntime;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.team.TeamRelations;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class WhiteWingActionsRuntime {
    private static final AtomicLong EPOCH = new AtomicLong();
    private static final Map<LivingEntity, Session> SESSIONS = new IdentityHashMap<>();
    private static final Map<UUID, EnumMap<WhiteWingAction, Long>> COOLDOWNS = new HashMap<>();

    private WhiteWingActionsRuntime() {
    }

    public static boolean active(LivingEntity subject) {
        if (!subject.isAlive() || subject.isRemoved() || subject.isSpectator() || subject.isPassenger()) return false;
        if (CategoryDamageRuntime.electricalInterruptionTicks(subject) > 0)
            return false;
        var existing = SESSIONS.get(subject);
        if (existing != null && existing.externalActor != null && existing.flight != null) {
            return existing.level == subject.level() && existing.externalActor.resource().current() > 1e-5;
        }
        if (subject instanceof ServerPlayer player)
            return !player.hasDisconnected() && WhiteWing.Server.isActive(player)
                    && AbilitySystemServer.getSystem(player).getPlayerStatus(player.getUUID()) != AbilityData.Status.OVERLOAD;
        var state = EntityAbilityService.inspect(subject).orElse(null);
        return state != null && state.enabled(Skills.WHITE_WING.get().getKey()) && EntityAbilityService.canAct(subject)
                && SkillTuning.isSkillEnabled(subject.level().getServer(), Skills.WHITE_WING.get())
                && EntityAbilityService.isRunning(subject, Skills.WHITE_WING.get().getKey());
    }

    public static AbilityActorContext context(ServerPlayer player) {
        var skill = Skills.WHITE_WING.get();
        return AbilityActorContext.of(player, skill, AbilitySystemServer.resourceAccount(player, skill, Math.max(1, skill.getIterationTicks(player))));
    }

    private static @Nullable AbilityActorContext authoritative(AbilityActorContext requested) {
        if (requested.skill() != Skills.WHITE_WING.get() || !requested.level().getServer().isSameThread()) return null;
        var existing = SESSIONS.get(requested.subject());
        if (existing != null && existing.externalActor != null && existing.level == requested.level()) {
            return existing.externalActor;
        }
        if (requested.subject() instanceof ServerPlayer player) return context(player);
        var subject = requested.subject();
        var state = EntityAbilityService.inspect(subject).orElse(null);
        return state == null ? null : new AbilityActorContext(subject, Skills.WHITE_WING.get(), state.profile().abilityPower(),
                state.profile().damageMultiplier(), state.milestone(Skills.WHITE_WING.get().getKey()), state.cp());
    }

    public static void activate(AbilityActorContext actor) {
        var skill = Skills.WHITE_WING.get();
        if (actor.skill() != skill || !actor.level().getServer().isSameThread()) return;
        var subject = actor.subject();
        var session = session(subject);
        session.externalActor = actor;
        if (session.flight != null) return;
        session.flight = WingFlightService.start(actor, skill.getKey(), 1, 1);
        publish(subject, session, 0);
        if (session.flight != null) SkillSounds.WHITE_WING_OPEN.play(subject);
    }

    public static void activate(LivingEntity subject) {
        var session = session(subject);
        if (session.flight != null) return;
        var skill = Skills.WHITE_WING.get();
        AbilityActorContext actor;
        if (subject instanceof ServerPlayer player) actor = context(player);
        else {
            var state = EntityAbilityService.inspect(subject).orElseThrow();
            actor = new AbilityActorContext(subject, skill, state.profile().abilityPower(),
                    state.profile().damageMultiplier(), state.milestone(skill.getKey()), state.cp());
        }
        session.flight = WingFlightService.start(actor, skill.getKey(), 1, 1);
        publish(subject, session, 0);
        if (session.flight != null) SkillSounds.WHITE_WING_OPEN.play(subject);
    }

    private static Session session(LivingEntity subject) {
        var old = SESSIONS.get(subject);
        if (old != null && old.level == subject.level()) return old;
        close(subject);
        return SESSIONS.computeIfAbsent(subject, Session::new);
    }

    public static boolean isGuarding(LivingEntity subject) {
        var session = SESSIONS.get(subject);
        return session != null && session.guard != null;
    }

    public static boolean isDashing(LivingEntity subject) {
        var session = SESSIONS.get(subject);
        return session != null && session.action == WhiteWingAction.DASH;
    }

    public static void control(LivingEntity subject, long epoch, long sequence, WingControlIntent input) {
        var session = SESSIONS.get(subject);
        if (session != null && session.flight != null && session.epoch == epoch
                && sequence > session.controlSequence && active(subject)) {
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

    private static boolean canGuard(LivingEntity subject, boolean standalone) {
        if (!standalone) return active(subject);
        if (!(subject instanceof ServerPlayer player) || player.hasDisconnected() || !player.isAlive()
                || player.isSpectator() || player.isRemoved()) return false;
        var skill = Skills.WHITE_WING.get();
        return skill.isAccessible(player) && SkillTuning.isSkillEnabled(player, skill) && skill.getRuntimeData(player).isPresent()
                && AbilitySystemServer.getSystem(player).getPlayerStatus(player.getUUID()) != AbilityData.Status.OVERLOAD
                && CategoryDamageRuntime.electricalInterruptionTicks(player) == 0;
    }

    public static AbilityCastResult checkGuard(ServerPlayer player, List<LivingEntity> targets, float multiplier) {
        return checkGuard(player, targets, multiplier, Map.of());
    }

    public static AbilityCastResult checkGuard(ServerPlayer player, List<LivingEntity> targets, float multiplier,
                                               Map<LivingEntity, PrecisionTarget> bindings) {
        if (targets.stream().noneMatch(target -> isGuardTarget(player, target, bindings)))
            return AbilityCastResult.INVALID_TARGET;
        return checkGuard(context(player), true, multiplier);
    }

    private static AbilityCastResult checkGuard(AbilityActorContext actor, boolean standalone, float multiplier) {
        if (!canGuard(actor.subject(), standalone) || !Float.isFinite(multiplier) || multiplier <= 0) {
            return AbilityCastResult.INACTIVE;
        }
        if (standalone && renewableGuard(actor.subject()) != null) return AbilityCastResult.ACCEPTED;
        return actor.resource().current() + 1e-6 < actionCost(actor, WhiteWingAction.GUARD, multiplier)
                ? AbilityCastResult.INSUFFICIENT_CP : AbilityCastResult.ACCEPTED;
    }

    private static @Nullable GuardCast renewableGuard(LivingEntity subject) {
        var session = SESSIONS.get(subject);
        var guard = session == null ? null : session.guard;
        return guard != null && guard.standalone && guard.debit == null
                && VectorGuardActions.canRenewTargets(guard.protection) ? guard : null;
    }

    private static boolean isGuardTarget(ServerPlayer player, LivingEntity target, Map<LivingEntity, PrecisionTarget> bindings) {
        var binding = bindings.get(target);
        if (binding != null) return binding.caster() == player && binding.entity() == target && binding.valid();
        return target.level() == player.level() && target.isAlive() && !target.isRemoved() && !target.isSpectator();
    }

    public static @Nullable AbilityExecutionHandle tryGuard(ServerPlayer player, List<LivingEntity> targets, float multiplier) {
        return tryGuard(player, targets, multiplier, Map.of());
    }

    public static @Nullable AbilityExecutionHandle tryGuard(ServerPlayer player, List<LivingEntity> targets, float multiplier,
                                                            Map<LivingEntity, PrecisionTarget> bindings) {
        var selected = targets.stream().filter(target -> isGuardTarget(player, target, bindings)).toList();
        if (selected.isEmpty()) return null;
        return tryGuard(context(player), selected, multiplier, bindings);
    }

    private static @Nullable AbilityExecutionHandle tryGuard(AbilityActorContext actor,
                                                             @Nullable List<LivingEntity> targets, float multiplier, Map<LivingEntity, PrecisionTarget> bindings) {
        var subject = actor.subject();
        boolean standalone = targets != null;
        if (checkGuard(actor, standalone, multiplier) != AbilityCastResult.ACCEPTED) return null;
        if (targets != null) {
            var existing = renewableGuard(subject);
            if (existing != null) return VectorGuardActions.renewTargets(existing.protection, targets, bindings);
        }
        var debit = actor.resource().debit(actionCost(actor, WhiteWingAction.GUARD, multiplier));
        if (debit == null) return null;
        var session = session(subject);
        if (!standalone) activate(subject);
        BooleanSupplier enabled = () -> SESSIONS.get(subject) == session && canGuard(subject, standalone);
        VectorOperationAuthority authority = (context, projectile, request) ->
                enabled.getAsBoolean();
        Consumer<VectorGuardActions.GuardImpact> impact = hit -> {
            if (SESSIONS.get(subject) != session || session.guard == null) return;
            if (hit.target().level() == subject.level())
                publish(subject, session, hit.resolution().absorbed() > 0 ? (float) hit.resolution().absorbed() : .5f,
                        hit.position());
        };
        VectorGuardActions.Protection protection;
        try {
            protection = standalone
                    ? VectorGuardActions.protectTargets(actor, targets, enabled, authority, impact, bindings)
                    : VectorGuardActions.protectArea(actor, target -> maySupport(subject, target), enabled, authority, impact);
        } catch (RuntimeException failure) {
            debit.rollback();
            throw failure;
        }
        var guard = new GuardCast(protection, standalone, debit);
        guard.previous = session.guard;
        session.guard = guard;
        publish(subject, session, 0);
        SkillSounds.WHITE_WING_GUARD.play(subject);
        if (subject instanceof ServerPlayer player) Skills.WHITE_WING.get().reportTrigger(player);
        return new AbilityExecutionHandle() {
            public boolean tick() {
                return SESSIONS.get(subject) == session && session.guard == guard;
            }

            public void stop() {
                if (!tick()) return;
                var previous = guard.previous;
                guard.previous = null;
                session.guard = previous;
                stopGuard(guard);
                finishState(subject, session);
            }
        };
    }

    public static AbilityCastResult check(AbilityActorContext requestedActor, WhiteWingAction action,
                                          @Nullable LivingEntity ally, float programMultiplier) {
        var actor = authoritative(requestedActor);
        if (actor == null) return AbilityCastResult.INACTIVE;
        if (action == WhiteWingAction.GUARD) return checkGuard(actor, false, programMultiplier);
        var subject = actor.subject();
        if (!actor.level().getServer().isSameThread() || actor.skill() != Skills.WHITE_WING.get()
                || !active(subject) || subject.isPassenger()
                || !Float.isFinite(programMultiplier) || programMultiplier <= 0) return AbilityCastResult.INACTIVE;
        var session = SESSIONS.get(subject);
        if (session != null && session.running != null) return AbilityCastResult.BUSY;
        if (COOLDOWNS.getOrDefault(subject.getUUID(), new EnumMap<>(WhiteWingAction.class))
                .getOrDefault(action, 0L) > actor.level().getGameTime()) return AbilityCastResult.COOLDOWN;
        return actor.resource().current() + 1e-6 < actionCost(actor, action, programMultiplier)
                ? AbilityCastResult.INSUFFICIENT_CP : AbilityCastResult.ACCEPTED;
    }

    private static double actionCost(AbilityActorContext actor, WhiteWingAction action, float multiplier) {
        var skill = Skills.WHITE_WING.get();
        var subject = actor.subject();
        double tuning = subject instanceof ServerPlayer player
                ? SkillTuning.costMultiplier(player, skill)
                * AbilitySystemServer.getSystem(player).getPlayerCalculationIntensity(player.getUUID())
                : SkillTuning.costMultiplier(subject.level().getServer(), skill);
        return action.cost * tuning * multiplier;
    }

    public static @Nullable AbilityExecutionHandle tryAction(AbilityActorContext requestedActor, WhiteWingAction action,
                                                             @Nullable LivingEntity ally, Predicate<LivingEntity> hostile, float programMultiplier) {
        return tryAction(requestedActor, action, ally, hostile, programMultiplier, 1.0f);
    }

    private static @Nullable AbilityExecutionHandle tryAction(AbilityActorContext requestedActor, WhiteWingAction action,
                                                              @Nullable LivingEntity ally, Predicate<LivingEntity> hostile, float programMultiplier, float damageScale) {
        var actor = authoritative(requestedActor);
        if (actor == null || !Float.isFinite(damageScale) || damageScale <= 0) return null;
        if (action == WhiteWingAction.GUARD) return tryGuard(actor, null, programMultiplier, Map.of());
        if (check(actor, action, ally, programMultiplier) != AbilityCastResult.ACCEPTED) return null;
        var debit = actor.resource().debit(actionCost(actor, action, programMultiplier));
        if (debit == null) return null;
        var subject = actor.subject();
        activate(subject);
        var session = SESSIONS.get(subject);
        stopAction(session);
        session.action = action;
        session.start = subject.getEyePosition();
        session.end = session.start;
        session.blade = -1;
        session.debit = debit;
        try {
            session.running = switch (action) {
                case SWEEP ->
                        VectorWingActions.slash(actor, hostile, segment -> segment(subject, session, segment), damageScale);
                case DASH ->
                        VectorWingActions.dash(actor, hostile, segment -> segment(subject, session, segment), damageScale);
                case GUARD -> throw new IllegalStateException("Guard uses its own session");
            };
        } catch (RuntimeException failure) {
            stopAction(session);
            throw failure;
        }
        long deadline = actor.level().getGameTime() + action.cooldown;
        COOLDOWNS.values().removeIf(cooldowns -> cooldowns.values().stream().allMatch(end -> end <= actor.level().getGameTime()));
        COOLDOWNS.computeIfAbsent(subject.getUUID(), ignored -> new EnumMap<>(WhiteWingAction.class)).put(action, deadline);
        var owned = session.running;
        publish(subject, session, 0);
        (action == WhiteWingAction.DASH ? SkillSounds.WHITE_WING_DASH : SkillSounds.WHITE_WING_BLADES).play(subject);
        if (subject instanceof ServerPlayer player) Skills.WHITE_WING.get().reportTrigger(player);
        return new AbilityExecutionHandle() {
            public boolean tick() {
                return SESSIONS.get(subject) == session && session.running == owned;
            }

            public void stop() {
                if (SESSIONS.get(subject) != session || session.running != owned) return;
                boolean pending = session.debit != null;
                stopAction(session);
                if (pending) COOLDOWNS.get(subject.getUUID()).remove(action, deadline);
                publish(subject, session, 0);
            }
        };
    }

    public static @Nullable AbilityExecutionHandle tryAction(ServerPlayer player, WhiteWingAction action,
                                                             @Nullable LivingEntity ally, float multiplier) {
        return tryAction(player, action, ally, multiplier, 1.0f);
    }

    public static @Nullable AbilityExecutionHandle tryAction(ServerPlayer player, WhiteWingAction action,
                                                             @Nullable LivingEntity ally, float multiplier, float damageScale) {
        return tryAction(context(player), action, ally, target -> target != player && target.isAlive()
                && !CtaFriendlyFireWhitelist.shouldProtect(player, target), multiplier, damageScale);
    }

    private static void segment(LivingEntity subject, Session session, VectorWingActions.BladeSegment segment) {
        if (SESSIONS.get(subject) != session) return;
        session.start = segment.start();
        session.end = segment.end();
        session.blade = segment.blade();
        publish(subject, session, segment.blocked() ? .5f : 0);
    }

    public static void tick(LivingEntity subject) {
        if (!active(subject)) {
            stop(subject);
            tickGuard(subject);
            return;
        }
        activate(subject);
        tickGuard(subject);
        var session = SESSIONS.get(subject);
        if (session == null || session.flight == null) return;
        var flight = session.flight;
        if (!isDashing(subject)) flight.tick();
        SkillSounds.WHITE_WING_FLY.loop(subject);
        if (subject instanceof ServerPlayer player) {
            var input = flight.input();
            WingFlightPose.sync(player,
                    isDashing(subject) || input.has(WingControlIntent.BOOST)
                            ? WingPose.FAST
                            : input.buttons() != 0 ? WingPose.SLOW
                            : WingFlightPose.coastingPose(player));
        }
        if (isGuarding(subject)) {
            var motion = subject.getDeltaMovement();
            var limited = WingFlightMotion.limitGuardSpeed(motion);
            if (limited != motion) subject.setDeltaMovement(limited);
        }
        if (session.running != null) {
            boolean firstTick = session.debit != null;
            if (session.debit != null) {
                session.debit.commit();
                session.debit = null;
            }

            if (SESSIONS.get(subject) != session || session.running == null || !active(subject)) {
                if (SESSIONS.get(subject) == session) stop(subject);
                return;
            }
            var running = session.running;
            boolean continuing = running.tick();
            if (firstTick && session.action == WhiteWingAction.SWEEP) {
                AbilityCastPresentation.triggerPose(subject, SkillCastPoseId.SLASH_SWEEP, 8);
            }

            if (SESSIONS.get(subject) != session || session.running != running) return;
            if (!continuing) {
                stopAction(session);
                publish(subject, session, 0);
            }
        }
        if (subject.tickCount % 10 == 0) publish(subject, session, 0);
    }

    public static void tickGuard(LivingEntity subject) {
        var session = SESSIONS.get(subject);
        if (session == null || session.guard == null) return;
        var guard = session.guard;
        if (guard.tick == session.level.getGameTime()) return;
        guard.tick = session.level.getGameTime();
        if (!canGuard(subject, guard.standalone) || subject.level() != session.level) {
            endGuard(subject, session);
            return;
        }
        var debit = guard.debit;
        var previous = guard.previous;
        guard.previous = null;
        stopGuard(previous);
        guard.debit = null;
        if (debit != null) debit.commit();
        if (SESSIONS.get(subject) != session || session.guard != guard) return;
        if (!guard.protection.tick()) endGuard(subject, session);
        else if (debit != null || guard.tick % 10 == 0) publish(subject, session, 0);
    }

    private static void stopGuard(@Nullable GuardCast guard) {
        for (var current = guard; current != null; current = current.previous) {
            try {
                current.protection.stop();
            } finally {
                if (current.debit != null) current.debit.rollback();
            }
        }
    }

    private static void endGuard(LivingEntity subject, Session session) {
        var guard = session.guard;
        if (guard == null) return;
        session.guard = null;
        SkillSounds.WHITE_WING_EXPIRE.play(subject);
        stopGuard(guard);
        finishState(subject, session);
    }

    private static void stopAction(Session session) {
        try {
            if (session.running != null) session.running.stop();
        } finally {
            try {
                if (session.debit != null) session.debit.rollback();
            } finally {
                session.running = null;
                session.debit = null;
                session.action = null;
                session.blade = -1;
            }
        }
    }

    public static void stop(LivingEntity subject) {
        var session = SESSIONS.get(subject);
        if (session == null) return;
        if (session.flight == null && (session.guard == null || session.guard.standalone)) return;
        try {
            stopAction(session);
        } finally {
            if (session.flight != null) session.flight.stop();
            session.flight = null;
            session.externalActor = null;
            if (session.guard != null && !session.guard.standalone) endGuard(subject, session);
            else finishState(subject, session);
        }
    }

    public static void close(LivingEntity subject) {
        var session = SESSIONS.get(subject);
        if (session == null) return;
        endGuard(subject, session);
        stop(subject);
    }

    private static void finishState(LivingEntity subject, Session session) {
        publish(subject, session, 0);
        if (session.flight == null && session.guard == null) SESSIONS.remove(subject, session);
    }

    public static void clear() {
        for (var subject : List.copyOf(SESSIONS.keySet())) close(subject);
        COOLDOWNS.clear();
    }

    public static void sendSnapshot(ServerPlayer observer, LivingEntity subject) {
        var session = SESSIONS.get(subject);
        if (session != null) MisakaNetworkServer.send(observer, packet(subject, session, 0, session.start));
    }

    private static WhiteWingStatePacket packet(LivingEntity subject, Session session, float impact, Vec3 start) {
        var guard = session.guard;
        while (guard != null && guard.debit != null) guard = guard.previous;
        var protectedIds = guard == null ? List.<Integer>of() : guard.protection.subjects().stream()
                .map(LivingEntity::getId).sorted().limit(WhiteWingStatePacket.MAX_VISUAL_TARGETS).toList();
        return new WhiteWingStatePacket(new WhiteWingStatePacket.State(subject.getId(), subject.getUUID(), session.epoch,
                ++session.sequence, session.level.getGameTime(), session.flight != null,
                session.action == null ? -1 : session.action.ordinal(), protectedIds,
                start, session.end, start.equals(session.start) ? session.blade : -1, impact));
    }

    private static void publish(LivingEntity subject, Session session, float impact) {
        publish(subject, session, impact, session.start);
    }

    private static void publish(LivingEntity subject, Session session, float impact, Vec3 start) {
        if (SESSIONS.get(subject) != session) return;
        var packet = packet(subject, session, impact, start);
        for (var observer : session.level.players()) {
            if (!ServerPlayerUtil.isOnline(observer)) continue;
            if (observer == subject || observer.distanceToSqr(subject) <= 128 * 128) {
                MisakaNetworkServer.send(observer, packet);
            }
        }
    }

    private static final class Session {
        final ServerLevel level;
        final long epoch = EPOCH.incrementAndGet();
        long sequence;
        long controlSequence = -1;
        WingFlightService.@Nullable Session flight;
        @Nullable AbilityActorContext externalActor;
        @Nullable AbilityExecutionHandle running;
        AbilityResourceAccount.@Nullable Debit debit;
        @Nullable WhiteWingAction action;
        @Nullable GuardCast guard;
        Vec3 start = Vec3.ZERO, end = Vec3.ZERO;
        int blade = -1;

        Session(LivingEntity entity) {
            level = (ServerLevel) entity.level();
        }
    }

    private static final class GuardCast {
        final VectorGuardActions.Protection protection;
        final boolean standalone;
        AbilityResourceAccount.@Nullable Debit debit;
        @Nullable GuardCast previous;
        long tick = Long.MIN_VALUE;

        GuardCast(VectorGuardActions.Protection protection, boolean standalone, AbilityResourceAccount.Debit debit) {
            this.protection = protection;
            this.standalone = standalone;
            this.debit = debit;
        }
    }
}
