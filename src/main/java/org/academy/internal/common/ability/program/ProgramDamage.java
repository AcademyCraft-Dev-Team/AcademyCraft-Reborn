package org.academy.internal.common.ability.program;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.api.server.entity.EntityDeathService;
import org.academy.api.server.entity.VitalSuppressionLease;
import org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection;
import org.academy.internal.common.ability.accelerator.skills.lv2.KineticEnergyApplied;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.world.damagesource.DamageCompletionDeclaration;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.internal.server.entity.EntityExecutionRuntime;
import org.academy.internal.server.entity.VitalSuppressionRuntime;
import org.academy.mixin.common.LivingEntityDamageInvoker;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ProgramDamage {
    private static final ScopedValue<Origin> ACTION = ScopedValue.newInstance();
    private static final int MAX_SUPPRESSIONS = 4096;
    private static final Map<Key, Suppression> SUPPRESSIONS = new HashMap<>();

    private ProgramDamage() {}

    private static ProgramSpacePolicy.@Nullable Mode captureMode(ServerPlayer actor) {
        if (actor.getExistingData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get()).orElse(false)
                && !actor.isSpectator() && CrossingTheAbyss.Server.isActive(actor)) {
            return new ProgramSpacePolicy.Mode(AcademyCraft.academy("crossing_the_abyss/" + actor.getUUID()),
                    true, CrossingTheAbyss.Server.damageEpoch(actor));
        }
        return ProgramSpacePolicy.capture(actor);
    }

    private static boolean stillEnabled(ServerPlayer actor, ProgramSpacePolicy.Mode mode) {
        return mode.enabled() && mode.equals(captureMode(actor));
    }

    static ProgramActionTransaction.ProgramAction bind(ProgramActionTransaction.ProgramAction action,
            ServerPlayer actor, UUID invocation, int node, Identifier nodeType) {
        var mode = captureMode(actor);
        if (mode == null) return action;
        var origin = new Origin(actor, invocation, node, nodeType, mode);
        return new ProgramActionTransaction.ProgramAction() {
            @Override public void validate() throws Exception {
                action.validate();
            }

            @Override public ProgramActionTransaction.Undo apply() throws Exception {
                return ScopedValue.where(ACTION, origin).call(action::apply);
            }
        };
    }

    /** Delayed carriers must capture at launch, not look up the shooter's current action on impact. */
    public static @Nullable Origin capture() {
        return ACTION.isBound() ? ACTION.get() : null;
    }

    public static boolean hurt(@Nullable Origin origin, LivingEntity target, SkillDamageSource original,
                               float amount, float percentage, @Nullable ProgramProjection projection,
                               BooleanSupplier ordinary) {
        if (!(original.getEntity() instanceof ServerPlayer actor)) return projection == null && ordinary.getAsBoolean();
        if (projection != null) {
            if (origin == null || origin.actor != actor || !projection.permits(actor, target, true)) return false;
        } else if (actor.level() != target.level()) return false;
        if (origin == null || origin.actor != actor || !stillEnabled(actor, origin.mode)) return ordinary.getAsBoolean();
        return DamageComposition.withMaximumHealthPart(target, original, percentage,
                () -> reduce(actor, origin.mode, target, original, amount, projection));
    }

    public static ProgramSpacePolicy.@Nullable Mode activeMode(DamageSource source) {
        if (!(source instanceof SkillDamageSource) || source instanceof Hit
                || !(source.getEntity() instanceof ServerPlayer actor)) return null;
        var origin = capture();
        if (origin != null && origin.actor == actor && stillEnabled(actor, origin.mode)) {
            return origin.mode;
        }
        if (actor.getExistingData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get()).orElse(false)
                && CrossingTheAbyss.Server.isActive(actor)) {
            var mode = captureMode(actor);
            if (mode != null && mode.enabled()) return mode;
        }
        return null;
    }

    /**
     * Applies Crossing-the-Abyss life reduction after OutputControl, KineticEnergyApplied,
     * TrueDamageCompatibility.notifyCustomHurt, and VectorReflection/ActorVectorReflection.
     */
    public static boolean applyAbyssAfterAmplification(LivingEntity target, DamageSource source,
                                                       float attackAmount, float beforeHealth,
                                                       ProgramSpacePolicy.Mode mode) {
        if (!(source.getEntity() instanceof ServerPlayer actor) || !(target.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || !(attackAmount > 0.0f) || !Float.isFinite(attackAmount)
                || !Float.isFinite(beforeHealth) || !(beforeHealth > 0.0f)
                || source.getDirectEntity() == target || FriendlyFireSetting.shouldPrevent(actor, target)) {
            return false;
        }
        if (ActorVectorReflection.protectedInstance(target)) {
            return false;
        }
        var key = new Key(actor.getUUID(), target.getUUID());
        if (!SUPPRESSIONS.containsKey(key) && SUPPRESSIONS.size() >= MAX_SUPPRESSIONS) return false;
        float remaining = Math.max(0.0f, beforeHealth - attackAmount);
        if (!(remaining < beforeHealth)) return false;
        var lease = VitalSuppressionRuntime.acquireAbyss(target, mode.source(), remaining);
        if (!lease.isActive()) return false;
        var previous = SUPPRESSIONS.put(key, new Suppression(actor, target, level, mode, lease));
        if (previous != null) previous.lease.close();
        var intentEvent = new LivingDamageIntentEvent(
                target, source, beforeHealth, target.getAbsorptionAmount(), attackAmount, true);
        intentEvent.markProjectionApplied(mode.source());
        NeoForge.EVENT_BUS.post(intentEvent);
        float inflicted = Math.max(0.0f, beforeHealth - remaining);
        target.getCombatTracker().recordDamage(source, inflicted);
        target.setLastHurtByPlayer(actor, 100);
        target.setLastHurtByMob(actor);
        var invoker = (LivingEntityDamageInvoker) target;
        invoker.academy$setLastHurt(attackAmount);
        invoker.academy$setLastDamageSource(source);
        invoker.academy$setLastDamageStamp(level.getGameTime());
        boolean lethal = remaining <= 0.0f;
        if (lethal) {
            EntityDeathService.completeLethalDamage(level, target, source);
            var hit = source instanceof SkillDamageSource skillSource
                    ? new Hit(actor, mode, level, target, skillSource, null)
                    : null;
            if (hit != null) {
                EntityExecutionRuntime.completeAbyss(actor, target, hit, mode.source().withSuffix("/lethal_damage"),
                        () -> lease.isActive() && hit.valid(actor, target));
            } else {
                EntityExecutionRuntime.completeAbyss(actor, target, source, mode.source().withSuffix("/lethal_damage"),
                        lease::isActive);
            }
        }
        SkillDamageUtil.completeDamageFeedback(target, source, lethal);
        DamageCompletionDeclaration.publish(
                target, source, attackAmount, inflicted);
        return true;
    }

    public static Optional<Boolean> reduceSkill(LivingEntity target, DamageSource source, float amount) {
        if (!(source instanceof SkillDamageSource skill) || source instanceof Hit
                || !(source.getEntity() instanceof ServerPlayer actor)) return Optional.empty();
        var origin = capture();
        if (origin != null && origin.actor == actor && stillEnabled(actor, origin.mode)) {
            return Optional.of(reduce(actor, origin.mode, target, skill, amount, null));
        }
        if (!actor.getExistingData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get()).orElse(false)
                || !CrossingTheAbyss.Server.isActive(actor)) return Optional.empty();
        var mode = captureMode(actor);
        if (mode == null || !mode.enabled()) return Optional.empty();
        return Optional.of(reduce(actor, mode, target, skill, amount, null));
    }

    private static boolean reduce(ServerPlayer actor, ProgramSpacePolicy.Mode mode, LivingEntity target,
                                  SkillDamageSource original, float amount, @Nullable ProgramProjection projection) {
        if (!(amount > 0) || !Float.isFinite(amount) || original.getDirectEntity() == target
                || !(target.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || projection == null && actor.level() != level
                || !ProgramProjection.accepts(actor, level, target, true)
                || FriendlyFireSetting.shouldPrevent(actor, target)) return false;
        amount = OutputControl.adjustDamage(original, amount);
        amount = KineticEnergyApplied.Events
                .augmentActorTrueDamage(target, original, amount);
        if (!(amount > 0) || !Float.isFinite(amount)) return false;
        TrueDamageCompatibility
                .notifyCustomHurt(target, level, original, amount);
        if (ActorVectorReflection.protectedInstance(target)) {
            amount = target instanceof ServerPlayer defender
                    ? VectorReflection.Server.hurtServer(defender, level, original, amount).getRight()
                    : ActorVectorReflection.intercept(target, original, amount);
            if (!(amount > 0) || !Float.isFinite(amount) || ActorVectorReflection.protectedInstance(target)) return false;
        }
        var key = new Key(actor.getUUID(), target.getUUID());
        if (!SUPPRESSIONS.containsKey(key) && SUPPRESSIONS.size() >= MAX_SUPPRESSIONS) return false;
        float before = TrueHealthOffsetRuntime.effectiveHealth(target);
        if (before == Float.POSITIVE_INFINITY) before = target.getMaxHealth();
        if (!Float.isFinite(before) || !(before > 0)) return false;
        float remaining = Math.max(0, before - amount);
        if (!(remaining < before)) return false;
        var lease = VitalSuppressionRuntime.acquireAbyss(target, mode.source(), remaining);
        if (!lease.isActive()) return false;
        var previous = SUPPRESSIONS.put(key, new Suppression(actor, target, level, mode, lease));
        if (previous != null) previous.lease.close();
        var intentEvent = new LivingDamageIntentEvent(
                target, original, before, target.getAbsorptionAmount(), amount, true);
        intentEvent.markProjectionApplied(mode.source());
        NeoForge.EVENT_BUS.post(intentEvent);
        float inflicted = Math.max(0.0f, before - remaining);
        target.getCombatTracker().recordDamage(original, inflicted);
        target.setLastHurtByPlayer(actor, 100);
        target.setLastHurtByMob(actor);
        var invoker = (LivingEntityDamageInvoker) target;
        invoker.academy$setLastHurt(amount);
        invoker.academy$setLastDamageSource(original);
        invoker.academy$setLastDamageStamp(level.getGameTime());
        boolean lethal = remaining == 0;
        if (lethal) {
            EntityDeathService.completeLethalDamage(level, target, original);
            var hit = new Hit(actor, mode, level, target, original, projection);
            EntityExecutionRuntime.completeAbyss(actor, target, hit, mode.source().withSuffix("/lethal_damage"),
                    () -> lease.isActive() && hit.valid(actor, target));
        }
        SkillDamageUtil.completeDamageFeedback(target, original, lethal);
        DamageCompletionDeclaration.publish(
                target, original, amount, inflicted);
        return true;
    }

    public static boolean permitsLethal(DamageSource source, LivingEntity actor, LivingEntity target) {
        return source instanceof Hit hit && hit.projection != null && hit.valid(actor, target);
    }

    public static int suppressedTargets(ServerPlayer player) {
        return (int) SUPPRESSIONS.values().stream().filter(state -> state.actor == player && state.lease.isActive()).count();
    }

    public static void release(ServerPlayer player) {
        release(player, false);
    }

    public static void releaseInactive(ServerPlayer player) {
        release(player, true);
    }

    private static void release(ServerPlayer player, boolean inactiveOnly) {
        SUPPRESSIONS.values().removeIf(state -> {
            if (state.actor != player || inactiveOnly && stillEnabled(player, state.mode)) return false;
            state.lease.close();
            return true;
        });
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post ignored) {
        if (SUPPRESSIONS.isEmpty()) return;
        var active = new HashMap<ServerPlayer, ProgramSpacePolicy.Mode>();
        SUPPRESSIONS.values().removeIf(state -> {
            if (state.lease.isActive() && state.target.level() == state.level && state.target.isAlive()
                    && !state.target.isRemoved() && state.mode.equals(active.computeIfAbsent(
                    state.actor, ProgramDamage::captureMode))) return false;
            state.lease.close();
            return true;
        });
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent ignored) {
        SUPPRESSIONS.values().forEach(state -> state.lease.close());
        SUPPRESSIONS.clear();
    }

    private record Key(UUID actor, UUID target) {}
    private record Suppression(ServerPlayer actor, LivingEntity target, ServerLevel level, ProgramSpacePolicy.Mode mode,
                               VitalSuppressionLease lease) {}

    public static final class Origin {
        private final ServerPlayer actor;
        private final UUID invocation;
        private final int node;
        private final Identifier nodeType;
        private final ProgramSpacePolicy.Mode mode;

        private Origin(ServerPlayer actor, UUID invocation, int node, Identifier nodeType, ProgramSpacePolicy.Mode mode) {
            this.actor = actor;
            this.invocation = invocation;
            this.node = node;
            this.nodeType = nodeType;
            this.mode = mode;
        }
    }

    /** One object per authorized impact. No arbitrary CTA, reflected or reused source can authorize another victim. */
    private static final class Hit extends SkillDamageSource {
        private final ServerPlayer owner;
        private final ProgramSpacePolicy.Mode mode;
        private final ServerLevel level;
        private final LivingEntity target;
        private final @Nullable ProgramProjection projection;
        private final int tick;
        private final boolean hostility;

        private Hit(ServerPlayer owner, ProgramSpacePolicy.Mode mode, ServerLevel level, LivingEntity target, SkillDamageSource source,
                    @Nullable ProgramProjection projection) {
            super(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(DamageTypes.CTA),
                    source.getDirectEntity(), owner, source.getSkill(), source.electricalChargePoints());
            this.owner = owner;
            this.mode = mode;
            this.level = level;
            this.target = target;
            this.projection = projection;
            this.tick = level.getServer().getTickCount();
            this.hostility = source.canMarkHostility();
        }

        @Override public boolean canMarkHostility() {
            return hostility;
        }

        private boolean valid(LivingEntity actor, LivingEntity victim) {
            return actor == owner && target == victim && tick == level.getServer().getTickCount()
                    && target.level() == level && stillEnabled(owner, mode)
                    && (projection != null ? projection.permits(owner, target, false)
                    : actor.level() == level && ProgramProjection.accepts(owner, level, target, false));
        }
    }
}
