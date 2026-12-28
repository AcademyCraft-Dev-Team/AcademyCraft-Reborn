package org.academy.api.server.ability;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import org.academy.api.common.ability.vector.WingBladeGeometry;
import org.academy.api.common.util.ViewTargetScanner;
import org.academy.api.server.damage.AbilityDamageService;
import org.academy.api.server.team.TeamRelations;
import org.academy.api.common.structure.StructureQueries;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.world.damagesource.DamageTypes;

import java.util.HashSet;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/** Authorized wing effects. Entry points own cast costs, cooldowns and actor permissions. */
public final class VectorWingActions {
    public record BladeSegment(int blade, Vec3 start, Vec3 end, boolean blocked) {}

    private VectorWingActions() {}

    public static AbilityExecutionHandle slash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                                Consumer<BladeSegment> segments) {
        return slash(actor, permitted, segments, 1.0f);
    }

    public static AbilityExecutionHandle slash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                                Consumer<BladeSegment> segments, float damageScale) {
        requireThread(actor);
        Objects.requireNonNull(permitted);
        Objects.requireNonNull(segments);
        var origin = actor.subject().getEyePosition();
        var level = actor.level();
        var direction = actor.subject().getLookAngle();
        var attackAttribute = actor.subject().getAttribute(Attributes.ATTACK_DAMAGE);
        var attack = attackAttribute == null ? 0 : attackAttribute.getValue();
        return new AbilityExecutionHandle() {
            private final Set<UUID> hit = new HashSet<>();
            private int age;
            private long lastTick = Long.MIN_VALUE;
            private boolean stopped;

            @Override public boolean tick() {
                if (stopped || invalid(actor, level) || age >= WingBladeGeometry.SLASH_TICKS) return false;
                var now = actor.level().getGameTime();
                if (lastTick == now) return true;
                lastTick = now;
                int bladeTicks = WingBladeGeometry.SLASH_TICKS / WingBladeGeometry.BLADE_COUNT;
                int blade = age / bladeTicks;
                int step = age % bladeTicks;
                if (step == 0) hit.clear();
                var tips = new ArrayList<Vec3>();
                var bounds = new AABB(origin, origin);
                WorldBlockTargets.Target lastClip = null;
                for (int sample = 0; sample <= WingBladeGeometry.SWEEP_SAMPLES_PER_TICK; sample++) {
                    double progress = (step + (double) sample / WingBladeGeometry.SWEEP_SAMPLES_PER_TICK) / bladeTicks;
                    var tip = WingBladeGeometry.slashPoint(origin, direction, blade, progress, WingBladeGeometry.SLASH_RANGE);
                    lastClip = WorldBlockTargets.clip(actor.subject(), origin, tip, ClipContext.Block.COLLIDER);
                    tips.add(lastClip.position());
                    bounds = bounds.minmax(new AABB(lastClip.position(), lastClip.position()));
                }
                for (var target : level.getEntitiesOfClass(LivingEntity.class, bounds.inflate(WingBladeGeometry.BLADE_RADIUS),
                        candidate -> eligible(actor, candidate, hit, permitted))) {
                    boolean intersects = tips.stream().anyMatch(tip -> WingBladeGeometry.intersectsBlade(
                            target.getBoundingBox(), origin, tip, WingBladeGeometry.BLADE_RADIUS));
                    if (intersects && StructureQueries.clearSightline(level, origin, target.getBoundingBox().getCenter())) {
                        damage(actor, target, hit, (float) ((attack + 40) * actor.damageMultiplier() * damageScale / 4),
                                0.0125f * damageScale, null);
                    }
                }
                segments.accept(new BladeSegment(blade, origin, lastClip.position(), lastClip.hit()));
                age++;
                return age < WingBladeGeometry.SLASH_TICKS;
            }
            @Override public void stop() { stopped = true; hit.clear(); }
        };
    }

    public static AbilityExecutionHandle dash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                               Consumer<BladeSegment> segments) {
        return dash(actor, permitted, segments, 1.0f);
    }

    public static AbilityExecutionHandle dash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                               Consumer<BladeSegment> segments, float damageScale) {
        requireThread(actor);
        Objects.requireNonNull(permitted);
        Objects.requireNonNull(segments);
        var subject = actor.subject();
        var level = actor.level();
        var origin = subject.position();
        var direction = subject.getLookAngle();
        var source = Identifier.fromNamespaceAndPath("academy", "wing_dash/" + UUID.randomUUID());
        GravityControl.set(subject, source, true);
        return new AbilityExecutionHandle() {
            private final Set<UUID> hit = new HashSet<>();
            private int age;
            private long lastTick = Long.MIN_VALUE;
            private boolean stopped;

            @Override public boolean tick() {
                if (stopped || invalid(actor, level) || subject.isPassenger() || age >= WingBladeGeometry.DASH_TICKS) {
                    stop();
                    return false;
                }
                var now = actor.level().getGameTime();
                if (lastTick == now) return true;
                lastTick = now;
                var start = subject.position();
                var desired = WingBladeGeometry.dashPoint(origin, direction,
                        (double) (age + 1) / WingBladeGeometry.DASH_TICKS, WingBladeGeometry.DASH_DISTANCE);
                EntityMotionGuard.runWithMotionSource(subject, () -> {
                    subject.move(MoverType.SELF, desired.subtract(start));
                    subject.setDeltaMovement(Vec3.ZERO);
                });
                subject.resetFallDistance();
                var end = subject.position();
                if (subject instanceof ServerPlayer player) {
                    EntityMotionGuard.runWithMotionSource(player, () -> player.connection.teleport(
                            end.x, end.y, end.z, player.getYRot(), player.getXRot()));
                }
                boolean blocked = end.distanceToSqr(desired) > 1.0E-4;
                strike(actor, start.add(0, subject.getBbHeight() * 0.5, 0),
                        end.add(0, subject.getBbHeight() * 0.5, 0), hit, permitted,
                        (float) (24 * actor.damageMultiplier() * damageScale), 0.02f * damageScale, direction);
                segments.accept(new BladeSegment(0, start, end, blocked));
                age++;
                if (blocked || age >= WingBladeGeometry.DASH_TICKS) { stop(); return false; }
                return true;
            }
            @Override public void stop() {
                if (stopped) return;
                stopped = true;
                GravityControl.set(subject, source, false);
                hit.clear();
            }
        };
    }

    private static void strike(AbilityActorContext actor, Vec3 start, Vec3 end, Set<UUID> hit,
                               Predicate<LivingEntity> permitted, float fixedDamage, float maximumRatio,
                               Vec3 knockbackDirection) {
        var displacement = end.subtract(start);
        var distance = displacement.length();
        if (distance < 1.0E-6) return;
        for (var target : ViewTargetScanner.scan(actor.level(), actor.subject(), LivingEntity.class,
                start, displacement, distance, ViewTargetScanner.inflatedAabbSegment(WingBladeGeometry.BLADE_RADIUS),
                candidate -> eligible(actor, candidate, hit, permitted)
                        && StructureQueries.clearSightline(actor.level(), start, candidate.getBoundingBox().getCenter()))) {
            damage(actor, target, hit, fixedDamage, maximumRatio, knockbackDirection);
        }
    }

    private static boolean eligible(AbilityActorContext actor, LivingEntity candidate, Set<UUID> hit,
                                    Predicate<LivingEntity> permitted) {
        return candidate != actor.subject() && candidate.isAlive() && !candidate.isSpectator()
                && !hit.contains(candidate.getUUID()) && permitted.test(candidate)
                && !TeamRelations.areAllied(actor.subject(), candidate)
                && !TeamRelations.areAllied(candidate, actor.subject());
    }

    private static void damage(AbilityActorContext actor, LivingEntity target, Set<UUID> hit,
                               float fixedDamage, float maximumRatio, @Nullable Vec3 knockbackDirection) {
        // One attempt per blade also prevents a rejected writer from being spammed every segment.
        hit.add(target.getUUID());
        var maximum = EntityControlApi.getTrueMaxHealth(target);
        if (!Float.isFinite(maximum) || maximum <= 0) maximum = target.getMaxHealth();
        if (!Float.isFinite(maximum) || maximum <= 0) return;
        var maximumPart = maximum * maximumRatio;
        var result = AbilityDamageService.apply(actor.subject(), target, actor.skill(),
                new AbilityDamageService.Request(fixedDamage + maximumPart, maximumPart, DamageTypes.CTA, null));
        if (!result.applied() || (result.healthLost() <= 0 && result.absorptionLost() <= 0)) return;
        // Direct health settlement already sends DamageEvent, but skips hurtServer's directional animation.
        // Restore only the confirmed hit's animation; do not issue another damage event or hurt call.
        if (!VectorGuardActions.suppressesHurtFeedback(target)) {
            target.hurtDuration = 10;
            target.hurtTime = target.hurtDuration;
            target.indicateDamage(target.getX() - actor.subject().getX(), target.getZ() - actor.subject().getZ());
        }
        if (knockbackDirection != null && EntityMotionGuard.canApplyMotionFrom(actor.subject(), target)) {
            EntityMotionGuard.runWithMotionSource(actor.subject(), () -> {
                target.setDeltaMovement(target.getDeltaMovement().add(knockbackDirection.normalize().scale(0.8)));
                target.hurtMarked = true;
            });
        }
    }

    private static boolean invalid(AbilityActorContext actor, ServerLevel level) {
        return !actor.subject().isAlive() || actor.subject().isRemoved() || actor.subject().level() != level;
    }

    private static void requireThread(AbilityActorContext actor) {
        if (!actor.level().getServer().isSameThread()) throw new IllegalStateException("Wing actions require the server thread");
    }
}
