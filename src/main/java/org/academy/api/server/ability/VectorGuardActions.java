package org.academy.api.server.ability;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.vector.VectorOperationAuthority;
import org.academy.api.server.ability.vector.VectorOperationRequest;
import org.academy.api.server.ability.vector.VectorOperationService;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileRedirects;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Source-owned, resource-backed protection for the caster and one explicitly selected ally. */
public final class VectorGuardActions {
    public static final int DURATION_TICKS = 80;
    public static final int MAXIMUM_DEFLECTIONS_PER_TICK = 4;
    public static final double PROJECTILE_COST = 2;
    private static final double INTERCEPTION_RADIUS = 1.5;
    private static final Map<LivingEntity, List<Guard>> PROTECTED = new IdentityHashMap<>();

    /** Health submissions have no source geometry and report the target's collision-box center. */
    public record GuardImpact(LivingEntity target, Vec3 position, HealthLossGuards.Resolution resolution) {}

    private VectorGuardActions() {}

    public static AbilityExecutionHandle protect(AbilityActorContext actor, @Nullable LivingEntity ally,
                                                  Predicate<LivingEntity> friendly,
                                                  VectorOperationAuthority authority, Consumer<GuardImpact> impacts) {
        if (!actor.level().getServer().isSameThread()) throw new IllegalStateException("Guard requires the server thread");
        return new Guard(actor, ally, Objects.requireNonNull(friendly),
                Objects.requireNonNull(authority), Objects.requireNonNull(impacts));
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

    private static final class Guard implements AbilityExecutionHandle {
        private final AbilityActorContext actor;
        private final ServerLevel level;
        private final @Nullable LivingEntity ally;
        private final Predicate<LivingEntity> friendly;
        private final VectorOperationAuthority authority;
        private final Consumer<GuardImpact> impacts;
        private final Identifier source;
        private final Set<LivingEntity> subjects = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        private final long expires;
        private long deflectionTick = Long.MIN_VALUE;
        private int deflections;
        private boolean stopped;

        Guard(AbilityActorContext actor, @Nullable LivingEntity ally, Predicate<LivingEntity> friendly,
              VectorOperationAuthority authority, Consumer<GuardImpact> impacts) {
            this.actor = actor;
            level = actor.level();
            this.ally = ally;
            this.friendly = friendly;
            this.authority = authority;
            this.impacts = impacts;
            source = Identifier.fromNamespaceAndPath("academy", "wing_guard/" + actor.subject().getUUID() + "/" + UUID.randomUUID());
            expires = level.getGameTime() + DURATION_TICKS;
        }

        private boolean valid() {
            return boundaryValid() && actor.subject().isAlive();
        }

        private boolean boundaryValid() {
            return !stopped && level.getGameTime() < expires && actor.subject().level() == level
                    && !actor.subject().isRemoved()
                    && (!(actor.subject() instanceof net.minecraft.server.level.ServerPlayer player) || !player.hasDisconnected());
        }

        private boolean eligible(LivingEntity target) {
            return target.level() == level && target.isAlive() && !target.isRemoved()
                    && (target == actor.subject() || target == ally && !target.isSpectator()
                    && friendly.test(target) && actor.subject().distanceToSqr(target) <= range() * range());
        }

        private double range() { return actor.milestone() >= 2 ? 12 : 8; }

        private void refresh() {
            if (!valid()) { stop(); return; }
            for (var target : List.copyOf(subjects)) if (!eligible(target)) remove(target);
            add(actor.subject());
            if (ally != null && ally != actor.subject() && eligible(ally)) add(ally);
        }

        private void add(LivingEntity target) {
            if (!subjects.add(target)) return;
            PROTECTED.computeIfAbsent(target, ignored -> new ArrayList<>()).add(this);
            HealthLossGuards.set(target, source, actor.resource(), actor.milestone() >= 3 ? 4 : 6, true,
                    resolution -> impacts.accept(new GuardImpact(target, target.getBoundingBox().getCenter(), resolution)),
                    () -> boundaryValid() && !target.isRemoved() && target.level() == level
                            && (target == actor.subject() || actor.subject().distanceToSqr(target) <= range() * range()));
        }

        private void remove(LivingEntity target) {
            subjects.remove(target);
            HealthLossGuards.set(target, source, actor.resource(), 1, false);
            var guards = PROTECTED.get(target);
            if (guards != null) {
                guards.remove(this);
                if (guards.isEmpty()) PROTECTED.remove(target);
            }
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
            var preparation = VectorOperationService.prepare(actor, authority, observation.handle(), request);
            if (!preparation.prepared() || preparation.plan().isEmpty()) return false;
            var debit = actor.resource().debit(PROJECTILE_COST);
            if (debit == null) return false;
            boolean applied = false;
            try {
                applied = VectorOperationService.apply(actor, preparation.plan().orElseThrow()).applied();
                if (!applied) return false;
                debit.commit();
                deflections++;
                impacts.accept(new GuardImpact(target, point,
                        new HealthLossGuards.Resolution(target.getHealth(), 0, PROJECTILE_COST, true)));
                return true;
            } finally {
                if (!applied) debit.rollback();
            }
        }

        @Override public boolean tick() {
            refresh();
            if (stopped) return false;
            for (var target : List.copyOf(subjects)) {
                for (var projectile : level.getEntitiesOfClass(Projectile.class,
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
