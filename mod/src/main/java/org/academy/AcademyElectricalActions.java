package org.academy;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.ability.electromaster.ElectromasterActions.BoltStyle;
import org.academy.api.server.ability.electromaster.ElectromasterActions.StrikeResult;
import org.academy.internal.common.ability.electromaster.arc.ElectromasterArcTargeting;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.academy.internal.common.ability.shared.linear.LinearAttackExecutor;
import org.academy.internal.common.ability.shared.linear.LinearAttackPayload;
import org.academy.internal.common.ability.shared.linear.LinearReflectionResolver;
import org.academy.internal.common.ability.shared.linear.LinearSegment;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.server.ability.ElectromasterGraphEffects;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

public final class AcademyElectricalActions {
    private AcademyElectricalActions() {
    }

    public static StrikeResult linearStrike(LivingEntity caster, Skill skill,
                                            SkillDamageSource source, Vec3 start, Vec3 end, float radius, float damage,
                                            Predicate<LivingEntity> allowed, BoltStyle style) {
        var hits = linearStrike(caster, skill, source, start, end, radius, damage, allowed,
                ElectromasterGraphEffects.BoltStyle.valueOf(style.name()));
        return new StrikeResult(hits.outboundHits(), hits.returnHits());
    }

    private static LinearAttackExecutor.ExecutionResult linearStrike(LivingEntity caster, Skill skill,
                                                                     SkillDamageSource source, Vec3 start, Vec3 end, float radius, float damage,
                                                                     Predicate<LivingEntity> allowed, ElectromasterGraphEffects.BoltStyle style) {
        var level = (ServerLevel) caster.level();
        var phase = ForcedEvolution.phase(caster);
        var payload = LinearAttackPayload.builder(caster, skill, phase.source(source), radius * phase.range)
                .damage(ignored -> damage * phase.damage)
                .targetFilter(ElectromasterArcTargeting::canDamageAlongArc)
                .outboundTargetFilter(entity -> !(entity instanceof LivingEntity living) || allowed.test(living))
                .build();
        var resolved = LinearReflectionResolver.resolve(level, new LinearSegment(start, end), payload);
        ElectromasterGraphEffects.spawnBolt(level, resolved.outbound().start(), resolved.outbound().end(), style, phase.range);
        resolved.returnSegment().ifPresent(segment -> ElectromasterGraphEffects.spawnBolt(level, segment.start(), segment.end(), style, phase.range));
        var sound = style == ElectromasterGraphEffects.BoltStyle.LANCE ? SkillSounds.THUNDER_LANCE_BOLT : SkillSounds.ARC_GENERATE_ZAP;
        sound.play(caster);
        return LinearAttackExecutor.execute(level, resolved, payload);
    }

    public static void fireArc(AbilityActorContext actor, LivingEntity target, Predicate<LivingEntity> allowed) {
        var source = SkillDamageSource.of(actor.subject(), actor.skill(), DamageTypes.ELECTRO_DAMAGE).withElectricalChargePoints(1);
        linearStrike(actor.subject(), actor.skill(), source, actor.subject().getEyePosition(),
                target.getBoundingBox().getCenter(), .125f, damage(actor, 8), allowed, ElectromasterGraphEffects.BoltStyle.ARC);
    }

    public static void fireLance(AbilityActorContext actor, LivingEntity target, Predicate<LivingEntity> allowed) {
        var start = actor.subject().getEyePosition();
        var direction = target.getBoundingBox().getCenter().subtract(start).normalize();
        var length = 32 * ForcedEvolution.phase(actor.subject()).range * SkillTuning.rangeMultiplier(actor.level(), actor.skill());

        var end = start.add(direction.scale(length));
        var hit = actor.level().clip(new ClipContext(start, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, actor.subject()));
        end = hit.getLocation();
        linearStrike(actor.subject(), actor.skill(), SkillDamageSource.of(actor.subject(), actor.skill(), DamageTypes.ELECTRO_DAMAGE).withElectricalChargePoints(1),
                start, end, 2, damage(actor, 20), candidate -> allowed.test(candidate)
                        && EntityAbilityService.clearSightline(actor.level(), start, candidate.getBoundingBox().getCenter()),
                ElectromasterGraphEffects.BoltStyle.LANCE);
    }

    public static float damage(AbilityActorContext actor, float base) {
        return (float) (base * actor.abilityPower() * actor.damageMultiplier());
    }

    public static boolean contactHit(LivingEntity caster, LivingEntity target, Skill skill, float damage,
                                     Predicate<LivingEntity> allowed, boolean particles) {
        if (!target.isAlive() || !allowed.test(target)) return false;
        var level = (ServerLevel) caster.level();
        var phase = ForcedEvolution.phase(caster);
        var source = phase.source(SkillDamageSource.of(caster, skill, DamageTypes.ELECTRO_DAMAGE));
        var applied = target.hurtServer(level, source, damage * phase.damage);
        if (particles && applied) {
            ElectromasterGraphEffects.spawnContactShock(level,
                    caster.getBoundingBox().getCenter(), target.getBoundingBox().getCenter(), phase.range);
        }
        return applied;
    }

    public static AbilityExecutionHandle electricalContact(AbilityActorContext actor, Predicate<LivingEntity> allowed) {
        return new AbilityExecutionHandle() {
            private int ticks;
            private boolean stopped;

            public boolean tick() {
                if (stopped) return false;
                if (++ticks % 20 == 0) {
                    double radius = 2 * ForcedEvolution.phase(actor.subject()).range * SkillTuning.rangeMultiplier(actor.level(), actor.skill());
                    for (var target : actor.level().getEntitiesOfClass(LivingEntity.class,
                            actor.subject().getBoundingBox().inflate(radius), allowed)) {
                        if (EntityAbilityService.clearSightline(actor.level(), actor.subject().getEyePosition(), target.getBoundingBox().getCenter()))
                            contactHit(actor.subject(), target, actor.skill(), damage(actor, 2), allowed, true);
                    }
                }
                return true;
            }

            public void stop() {
                stopped = true;
            }
        };
    }

    public static AbilityExecutionHandle lightningNova(AbilityActorContext actor, Predicate<LivingEntity> allowed) {
        return new Nova(actor, allowed);
    }

    private static final class Nova implements AbilityExecutionHandle {
        private final AbilityActorContext actor;
        private final Predicate<LivingEntity> allowed;
        private final long visualId = ElectromasterGraphEffects.nextNovaId();
        private final long seed;
        private final int duration;
        private final float radius;
        private final ForcedEvolution.Phase phase;
        private final Set<UUID> hits = new HashSet<>();
        private int ticks, phaseTicks, nextVisual = 1;
        private boolean echo, ended;

        private Nova(AbilityActorContext actor, Predicate<LivingEntity> allowed) {
            this.actor = actor;
            this.allowed = allowed;
            seed = actor.level().getRandom().nextLong();
            duration = actor.milestone() >= 2 ? Math.round(200 * 1.25f / 1.15f) : 200;
            phase = ForcedEvolution.phase(actor.subject());
            radius = phase.range * Math.round((actor.milestone() >= 2 ? 20 : 16) * SkillTuning.rangeMultiplier(actor.level(), actor.skill()));
        }

        public boolean tick() {
            if (ended || !actor.subject().isAlive()) return false;
            ticks++;
            if (++phaseTicks >= duration) {
                if (echo || actor.milestone() < 3) return false;
                echo = true;
                phaseTicks = 0;
                hits.clear();
                nextVisual = ticks;
            }
            float progress = (float) phaseTicks / duration;
            float current = echo ? radius * (1 - progress) : 1 + progress * radius;
            float inner = Math.max(0, current - 1.5f * phase.range), outer = echo ? current + 1.5f * phase.range : current;
            if (ticks >= nextVisual) {
                int visualTicks = Math.min(10, duration - phaseTicks);
                ElectromasterGraphEffects.spawnNovaRing(actor.level(), actor.subject().position(), actor.subject().getId(), 1,
                        current, (echo ? -1 : 1) * radius * 20 / duration, visualTicks / 20f, ticks / 20f, seed, visualId, ticks);
                nextVisual = ticks + visualTicks;
            }
            var source = phase.source(SkillDamageSource.of(actor.subject(), actor.skill(), DamageTypes.ELECTRO_DAMAGE)
                    .withElectricalChargePoints(echo ? 1 : 2));
            for (var target : actor.level().getEntitiesOfClass(LivingEntity.class,
                    actor.subject().getBoundingBox().inflate(outer), candidate -> allowed.test(candidate)
                            && !hits.contains(candidate.getUUID()))) {
                double distance = actor.subject().distanceToSqr(target);
                if (distance < inner * inner || distance > outer * outer) continue;
                hits.add(target.getUUID());
                target.hurtServer(actor.level(), source, phase.damage * damage(actor, echo ? 2 : 4));
            }
            return true;
        }

        public void stop() {
            ended = true;
            hits.clear();
        }
    }
}
