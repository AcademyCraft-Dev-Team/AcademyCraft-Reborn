package org.academy.api.server.ability;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.SkillProficiencyProfile;
import org.academy.api.server.ability.program.PrecisionTarget;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.vector.VectorOperationAuthority;
import org.academy.api.server.ability.vector.VectorOperationRequest;
import org.academy.api.server.ability.vector.VectorOperationService;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.reflection.VectorDefenseProficiency;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorDefenseCpBudget;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileRedirects;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.ability.program.CheckedProgramTarget;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Source-owned vector defense over an area or an explicitly selected group. */
public final class VectorGuardActions {
    public static final int DURATION_TICKS = 200;
    public static final double AREA_RADIUS = 24;
    public static final int MAXIMUM_DEFLECTIONS_PER_TICK = 4;
    private static final double INTERCEPTION_RADIUS = 1.5;
    private static final Map<LivingEntity, List<Guard>> PROTECTED = new IdentityHashMap<>();

    /** Health submissions have no source geometry and report the target's collision-box center. */
    public record GuardImpact(LivingEntity target, Vec3 position, HealthLossGuards.Resolution resolution) {}

    private VectorGuardActions() {}

    /** True while an active guard covers this subject on its owning server thread. */
    public static boolean suppressesHurtFeedback(LivingEntity target) {
        return anyCoveringGuard(target, guard -> true);
    }

    static boolean blocksWithCasterFilter(LivingEntity target, Predicate<ReflectionFilter.Data> blocks) {
        return anyCoveringGuard(target, guard -> guard.actor.subject() instanceof ServerPlayer caster
                && Skills.REFLECTION_FILTER.get().isEnabled(caster)
                && blocks.test(ReflectionFilter.Server.getOrCreateData(caster)));
    }

    private static boolean anyCoveringGuard(LivingEntity target, Predicate<Guard> matches) {
        if (!(target.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return false;
        var guards = PROTECTED.get(target);
        if (guards == null) return false;
        for (var guard : guards) {
            if (guard.boundaryValid() && guard.validTargetBoundary(target) && matches.test(guard)) return true;
        }
        return false;
    }

    public interface Protection extends AbilityExecutionHandle {
        List<LivingEntity> subjects();
    }

    /** Checks whether an explicit target guard can be renewed without starting a new cast. */
    public static boolean canRenewTargets(Protection protection) {
        return protection instanceof Guard guard && guard.level.getServer().isSameThread()
                && guard.explicitTargets && guard.valid();
    }

    /** Renews coverage in place. The returned handle restores the prior coverage on rollback. */
    public static @Nullable AbilityExecutionHandle renewTargets(Protection protection, Collection<LivingEntity> targets) {
        return renewTargets(protection, targets, Map.of());
    }

    public static @Nullable AbilityExecutionHandle renewTargets(Protection protection, Collection<LivingEntity> targets,
                                                                Map<LivingEntity, PrecisionTarget> bindings) {
        if (!(protection instanceof Guard guard) || !canRenewTargets(guard)) return null;
        return guard.renewTargets(Set.copyOf(targets), bindings);
    }

    public static Protection protectArea(AbilityActorContext actor, Predicate<LivingEntity> friendly,
                                         BooleanSupplier enabled, VectorOperationAuthority authority,
                                         Consumer<GuardImpact> impacts) {
        var caster = actor.subject();
        Predicate<LivingEntity> inArea = target -> caster.distanceToSqr(target) <= AREA_RADIUS * AREA_RADIUS
                && (target == caster || friendly.test(target));
        return protect(actor, () -> {
            var nearby = new ArrayList<LivingEntity>();
            nearby.add(caster);
            nearby.addAll(actor.level().getEntitiesOfClass(LivingEntity.class, caster.getBoundingBox().inflate(AREA_RADIUS),
                    target -> target != caster));
            return nearby;
        }, inArea, enabled, authority, impacts, false);
    }

    public static Protection protectTargets(AbilityActorContext actor, Collection<LivingEntity> targets,
                                            BooleanSupplier enabled, VectorOperationAuthority authority,
                                            Consumer<GuardImpact> impacts) {
        return protectTargets(actor, targets, enabled, authority, impacts, Map.of());
    }

    public static Protection protectTargets(AbilityActorContext actor, Collection<LivingEntity> targets,
                                            BooleanSupplier enabled, VectorOperationAuthority authority,
                                            Consumer<GuardImpact> impacts, Map<LivingEntity, PrecisionTarget> bindings) {
        var selected = Set.copyOf(targets);
        var guard = (Guard) protect(actor, () -> selected, _ -> true, enabled, authority, impacts, true);
        guard.coverage = new Coverage(() -> selected, guard.coverage.expires(), Map.copyOf(bindings));
        return guard;
    }

    private static Protection protect(AbilityActorContext actor, Supplier<Collection<LivingEntity>> targets,
                                      Predicate<LivingEntity> filter, BooleanSupplier enabled,
                                      VectorOperationAuthority authority, Consumer<GuardImpact> impacts,
                                      boolean explicitTargets) {
        if (!actor.level().getServer().isSameThread()) throw new IllegalStateException("Guard requires the server thread");
        return new Guard(actor, targets, filter, enabled,
                Objects.requireNonNull(authority), Objects.requireNonNull(impacts), explicitTargets);
    }

    public static AbilityExecutionHandle protect(AbilityActorContext actor, @Nullable LivingEntity ally,
                                                  Predicate<LivingEntity> friendly, VectorOperationAuthority authority,
                                                  Consumer<GuardImpact> impacts) {
        var caster = actor.subject();
        var selected = ally == null || ally == caster ? List.of(caster) : List.of(caster, ally);
        return protect(actor, () -> selected, target -> target == caster
                || friendly.test(target) && caster.distanceToSqr(target) <= AREA_RADIUS * AREA_RADIUS,
                () -> true, authority, impacts, false);
    }

    /** Called before native projectile movement, using this tick's complete swept path. */
    public static boolean intercept(Projectile projectile) {
        if (!(projectile.level() instanceof ServerLevel) || projectile.isRemoved()
                || VectorProjectileRedirects.isRedirected(projectile)) return false;
        var start = projectile.position();
        var end = start.add(projectile.getDeltaMovement());
        var bounds = projectile.getBoundingBox().minmax(projectile.getBoundingBox().move(projectile.getDeltaMovement()))
                .inflate(INTERCEPTION_RADIUS);
        var candidates = new ArrayList<Interception>();
        for (var target : projectile.level().getEntitiesOfClass(LivingEntity.class, bounds, PROTECTED::containsKey)) {
            var point = HostileProjectiles.sphereEntry(start, end, target.getBoundingBox().getCenter(), INTERCEPTION_RADIUS);
            if (point != null) candidates.add(new Interception(target, point));
        }
        candidates.sort(Comparator.comparingDouble(candidate -> start.distanceToSqr(candidate.point)));
        for (var candidate : candidates) if (intercept(projectile, candidate.target, candidate.point)) return true;
        return false;
    }

    /** Impact fallback for projectile subclasses that enter their native entity-hit method directly. */
    public static boolean intercept(Projectile projectile, LivingEntity target) {
        return intercept(projectile, target, target.getBoundingBox().getCenter());
    }

    private static boolean intercept(Projectile projectile, LivingEntity target, Vec3 point) {
        if (projectile.level().isClientSide() || VectorProjectileRedirects.isRedirected(projectile)) return false;
        var guards = PROTECTED.get(target);
        if (guards == null) return false;
        for (var guard : List.copyOf(guards)) if (guard.intercept(projectile, target, point)) return true;
        return false;
    }

    private record Interception(LivingEntity target, Vec3 point) {}

    private record Coverage(Supplier<Collection<LivingEntity>> targets, long expires, Map<LivingEntity, PrecisionTarget> bindings) {}

    private static final class Guard implements Protection {
        private final AbilityActorContext actor;
        private final ServerLevel level;
        private final boolean explicitTargets;
        private final Predicate<LivingEntity> filter;
        private final BooleanSupplier enabled;
        private final VectorOperationAuthority authority;
        private final Consumer<GuardImpact> impacts;
        private final Identifier source;
        private final Set<LivingEntity> subjects = Collections.newSetFromMap(new IdentityHashMap<>());
        private Coverage coverage;
        private long deflectionTick = Long.MIN_VALUE;
        private int deflections;
        private boolean stopped;

        Guard(AbilityActorContext actor, Supplier<Collection<LivingEntity>> targets, Predicate<LivingEntity> filter,
              BooleanSupplier enabled,
              VectorOperationAuthority authority, Consumer<GuardImpact> impacts, boolean explicitTargets) {
            this.actor = actor;
            level = actor.level();
            this.explicitTargets = explicitTargets;
            this.filter = filter;
            this.enabled = enabled;
            this.authority = authority;
            this.impacts = impacts;
            source = Identifier.fromNamespaceAndPath("academy", "wing_guard/" + actor.subject().getUUID() + "/" + UUID.randomUUID());
            coverage = new Coverage(targets, level.getGameTime() + DURATION_TICKS, Map.of());
        }

        private boolean valid() {
            return boundaryValid() && actor.subject().isAlive();
        }

        private boolean boundaryValid() {
            return !stopped && level.getGameTime() < coverage.expires() && actor.subject().level() == level
                    && !actor.subject().isRemoved()
                    && (!(actor.subject() instanceof ServerPlayer player) || !player.hasDisconnected())
                    && enabled.getAsBoolean();
        }

        private boolean eligible(LivingEntity target) {
            return target.isAlive() && validTargetBoundary(target);
        }

        private boolean validTargetBoundary(LivingEntity target) {
            var binding = coverage.bindings().get(target);
            return (binding == null ? target.level() == level
                    : binding.caster() == actor.subject() && binding.entity() == target && binding.valid())
                    && !target.isRemoved() && !target.isSpectator() && filter.test(target);
        }

        private void refresh() {
            if (!valid()) { stop(); return; }
            var targets = coverage.targets().get();
            for (var target : List.copyOf(subjects)) {
                if (!eligible(target) || explicitTargets && !targets.contains(target)) remove(target);
            }
            for (var target : targets) if (eligible(target)) add(target);
        }

        private AbilityExecutionHandle renewTargets(Set<LivingEntity> targets, Map<LivingEntity, PrecisionTarget> bindings) {
            var previous = coverage;
            var renewed = new Coverage(() -> targets, level.getGameTime() + DURATION_TICKS, Map.copyOf(bindings));
            coverage = renewed;
            refresh();
            return new AbilityExecutionHandle() {
                public boolean tick() { return coverage == renewed && valid(); }
                public void stop() {
                    if (stopped || coverage != renewed) return;
                    coverage = previous;
                    refresh();
                }
            };
        }

        @Override public List<LivingEntity> subjects() { return List.copyOf(subjects); }

        private void add(LivingEntity target) {
            if (!subjects.add(target)) return;
            PROTECTED.computeIfAbsent(target, ignored -> new ArrayList<>()).add(this);
            VectorHealthLedger.acquireGuard(target);
            HealthLossGuards.set(target, source, actor.resource(), this::resolveLoss, resolution -> {
                recordCost(VectorDefenseCpBudget.Channel.DAMAGE, resolution.cost());
                impacts.accept(new GuardImpact(target, target.getBoundingBox().getCenter(), resolution));
            }, () -> boundaryValid() && validTargetBoundary(target));
        }

        private void remove(LivingEntity target) {
            subjects.remove(target);
            HealthLossGuards.remove(target, source);
            VectorHealthLedger.releaseGuard(target);
            var guards = PROTECTED.get(target);
            if (guards != null) {
                guards.remove(this);
                if (guards.isEmpty()) PROTECTED.remove(target);
            }
        }

        private HealthLossGuards.Resolution resolveLoss(double current, double requested, double available) {
            var loss = (float) Math.max(0, current - Math.max(0, requested));
            var costSkill = Skills.VECTOR_REFLECTION.get();
            float maximum = (float) actor.resource().capacity();
            float intensity = 1;
            int milestone = EntityAbilityService.inspect(actor.subject())
                    .map(state -> state.milestone(costSkill.getKey())).orElse(0);
            if (actor.subject() instanceof ServerPlayer player) {
                intensity = AbilitySystemServer.getSystem(player).getPlayerCalculationIntensity(player.getUUID());
                milestone = VectorDefenseProficiency.effectiveMilestone(player, costSkill);
            }
            var result = VectorDefenseProficiency.calculate(loss, (float) available, maximum, intensity, milestone,
                    maximum * .01f, false);
            var cost = Math.min(available, actualCost(VectorDefenseCpBudget.Channel.DAMAGE, result.baseCpCost()));
            return new HealthLossGuards.Resolution(Math.max(0, requested) + result.processedDamage(),
                    result.processedDamage(), cost, loss > 0 && result.isFull());
        }

        private double actualCost(VectorDefenseCpBudget.Channel channel, float baseCost) {
            var skill = Skills.VECTOR_REFLECTION.get();
            if (!(actor.subject() instanceof ServerPlayer player)) {
                return baseCost * SkillTuning.costMultiplier(EntityAbilityService.config(actor.subject()), skill);
            }
            var system = AbilitySystemServer.getSystem(player);
            var budgeted = VectorDefenseCpBudget.limitBaseCost(player, channel, baseCost);
            var proficiency = skill.adjustProficiencyCost(player,
                    SkillProficiencyProfile.CostKind.CONTINUOUS, budgeted);
            var tuned = proficiency * SkillTuning.costMultiplier(player, skill);
            return Math.max(0, OutputControl.adjustCpCost(system, player.getUUID(), skill, tuned)
                    * system.getPlayerCalculationIntensity(player.getUUID()));
        }

        private void recordCost(VectorDefenseCpBudget.Channel channel, double cost) {
            if (actor.subject() instanceof ServerPlayer player) VectorDefenseCpBudget.record(player, channel, (float) cost);
        }

        private boolean intercept(Projectile projectile, LivingEntity target, Vec3 point) {
            if (!valid()) { stop(); return false; }
            if (!eligible(target) || !HostileProjectiles.isThreatTo(target, projectile)) return false;
            long now = level.getGameTime();
            if (deflectionTick != now) { deflectionTick = now; deflections = 0; }
            if (deflections >= MAXIMUM_DEFLECTIONS_PER_TICK) return false;
            var velocity = projectile.getDeltaMovement();
            double speed = velocity.length();
            if (!Double.isFinite(speed) || speed <= 1.0E-6) return false;
            var request = VectorOperationRequest.redirect(velocity.normalize().scale(-Math.min(128, speed)), 32);
            var observation = VectorOperationService.observe(projectile);
            var guard = coverage.bindings().get(target);
            var binding = guard == null ? null : CheckedProgramTarget.guardShot(guard, projectile);
            var preparation = binding == null ? VectorOperationService.prepare(actor, authority, observation.handle(), request)
                    : binding.within(() -> VectorOperationService.prepare(actor, authority, observation.handle(), request));
            if (!preparation.prepared() || preparation.plan().isEmpty()) return false;
            var cost = actualCost(VectorDefenseCpBudget.Channel.PROJECTILE,
                    VectorReflection.Server.projectileReflectionCost(speed));
            var debit = actor.resource().debit(cost);
            if (debit == null) return false;
            boolean applied = false;
            try {
                applied = VectorOperationService.apply(actor, preparation.plan().orElseThrow()).applied();
                if (!applied) return false;
                debit.commit();
                recordCost(VectorDefenseCpBudget.Channel.PROJECTILE, cost);
                deflections++;
                impacts.accept(new GuardImpact(target, point,
                        new HealthLossGuards.Resolution(target.getHealth(), 0, cost, true)));
                return true;
            } finally {
                if (!applied) debit.rollback();
            }
        }

        @Override public boolean tick() {
            refresh();
            if (stopped) return false;
            for (var target : List.copyOf(subjects)) {
                VectorHealthLedger.repair(target);
                for (var effect : List.copyOf(target.getActiveEffects())) {
                    if (VectorDefenseProtection.guardBlocksEffect(target, effect)) {
                        target.removeEffect(effect.getEffect());
                    }
                }
                for (var projectile : target.level().getEntitiesOfClass(Projectile.class,
                        target.getBoundingBox().inflate(INTERCEPTION_RADIUS))) {
                    VectorGuardActions.intercept(projectile);
                }
            }
            return true;
        }

        @Override public void stop() {
            if (stopped) return;
            stopped = true;
            for (var target : List.copyOf(subjects)) remove(target);
        }
    }
}
