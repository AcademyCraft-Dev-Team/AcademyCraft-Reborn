package org.academy.internal.common.ability.meltdowner.beam;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyBeamEffects;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.util.ViewTargetScanner;
import org.academy.api.server.ability.CoordinatedEmpowermentQuery;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.ability.meltdowner.BeamMeltEffects;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.meltdowner.skills.lv1.RadiationIntensify;
import org.academy.internal.common.ability.meltdowner.skills.lv2.MiningBeam;
import org.academy.internal.common.ability.meltdowner.skills.lv4.ParticleWaveCannon;
import org.academy.internal.common.ability.meltdowner.targeting.MeltdownerTargeting;
import org.academy.internal.common.ability.shared.linear.*;
import org.academy.internal.common.erosion.LivingErosion;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.util.LevelUtil;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.server.ability.AbilityEffectPolicy;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

public final class MeltdownerBeamActions {
    public static final float CANNON_CORE_RADIUS = 3f / 16;
    public static final float CANNON_TERRAIN_RADIUS = 10f / 16;
    private static final float PULSE_CORE_RADIUS = 2f / 16;
    private MeltdownerBeamActions() {
    }

    public static boolean hasMeltingSurface(Skill skill) {
        return skill == Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get()
                || skill == Skills.SCATTER_BOMB.get() || skill == Skills.PARTICLE_WAVE_CANNON.get()
                || skill == Skills.DISINTEGRATE.get() || skill == Skills.JET_STRIKE.get();
    }

    public static Optional<ResolvedLinearAttack> firePulse(ServerLevel level, ServerPlayer owner, LinearSegment path, Pulse pulse) {
        if (pulse.skill() == Skills.MINING_BEAM.get()) {
            var length = MiningBeam.executeMiningSegment(level, path, 0.25f, true, owner, owner);
            path = path.limitedTo(length);
        }
        var hitIndex = new AtomicInteger();
        var skill = pulse.skill();
        boolean coordinated = CoordinatedEmpowermentQuery.isCoordinated(owner);
        boolean coordinatedBeamSkill = coordinated
                && (skill == Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get()
                || skill == Skills.PARTICLE_WAVE_CANNON.get());
        if (coordinatedBeamSkill && path.length() < 128.0) {
            path = new LinearSegment(path.start(), path.start().add(path.direction().scale(128.0)));
        }
        var payload = LinearAttackPayload.builder(owner, skill, SkillDamageSource.of(owner, skill), 0.125f)
                .maximumHealthDamage(target -> hitIndex.get() == 0 && target instanceof LivingEntity living
                        ? living.getMaxHealth() * pulse.maxHealthRatio() : 0.0f)
                .preferPassengers(skill == Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get())
                .targetFilter(target -> skill != Skills.MINING_BEAM.get() || MiningBeam.canDamageEntity(target))
                .outboundTargetFilter(target -> !target.getUUID().equals(pulse.ignoredTarget())
                        && (!coordinatedBeamSkill || !(target instanceof LivingEntity living)
                        || !CoordinatedEmpowermentQuery.isCoordinatedAlly(owner, living))
                        && MeltdownerTargeting.canAffectNegatively(owner, target))
                .damage(target -> {
                    var living = target instanceof LivingEntity entity ? entity : null;
                    var index = hitIndex.get();
                    if (index > (pulse.proficiencyMilestone() >= 3 ? 1 : 0)) return 0.0f;
                    var marked = pulse.radiationEnabled() && living != null
                            && RadiationIntensify.isMarked(living, level.getGameTime());
                    var markMultiplier = Skills.RADIATION_INTENSIFY.get().hasProficiencyMilestone(owner, 2) ? 1.6f : 1.5f;
                    var damage = index == 0 ? pulse.baseDamage() : pulse.baseDamage() * 0.6f;
                    var maxHealthRatio = index == 0 ? pulse.maxHealthRatio() : 0.0f;
                    var maxHealth = living == null ? 0.0f : living.getMaxHealth();
                    return pulse.powerScaledBase()
                            ? MeltdownerBeamDamage.calculatePowerScaledBase(damage, maxHealthRatio, maxHealth,
                            pulse.abilityPower(), pulse.damageMultiplier(), marked, markMultiplier)
                            : MeltdownerBeamDamage.calculate(damage, maxHealthRatio, maxHealth,
                            pulse.damageMultiplier(), marked, markMultiplier);
                })
                .onHit((target, ignored, hurt) -> {
                    if (!hurt) return;
                    hitIndex.incrementAndGet();
                    if (skill == Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get())
                        SkillSounds.SINGLE_HIGH_SPEED_ELECTRON_BEAM_HIT.pulse(owner, target.position(), 3);
                    if (skill == Skills.SCATTER_BOMB.get())
                        SkillSounds.SCATTER_BOMB_HIT.pulse(owner, target.position(), 2);
                    if (pulse.radiationEnabled() && target instanceof LivingEntity living) {
                        RadiationIntensify.mark(owner, living, level.getGameTime());
                    }
                })
                .segmentContact((target, segment) -> allowsDamage(skill, target, segment))
                .onSegmentHurt((target, segment) -> {
                    if (hasMeltingSurface(skill))
                        BeamMeltEffects.meltHit(level, target, segment.start(), segment.end(), coreRadius(skill));
                }).build();
        var attack = LinearReflectionResolver.resolve(level, path, payload);
        var destroysBlocks = pulse.destroysBlocks() && DestroyBlocksSetting.canDestroyBlocks(owner, skill)
                && AbilityEffectPolicy.blockDestruction(level) != AbilityEffectPolicy.Decision.DENY;
        if (destroysBlocks) {
            var length = destroyPulseBlocks(level, owner, owner, attack.outbound(), pulse);
            if (length.isEmpty()) return Optional.empty();
            attack = attack.limitOutboundLength(length.getAsDouble());
        }
        if (pulse.destroysProjectiles()) destroyProjectiles(level, owner, attack.outbound());
        var outbound = LinearAttackExecutor.executeOutbound(level, attack, payload);
        if (attack.isRedirected()) {
            var reflector = attack.reflectionCandidate().orElseThrow().reflector();
            if (destroysBlocks) {
                attack = attack.limitReturnLength(destroyPulseBlocks(level, attack.reflectionCandidate().orElseThrow().terrainActor(owner), owner,
                        attack.returnSegment().orElseThrow(), pulse).orElse(0));
            }
            if (pulse.destroysProjectiles()) destroyProjectiles(level, reflector, attack.returnSegment().orElseThrow());
        }
        LinearAttackExecutor.executeReturn(level, attack, payload, outbound);
        if (coordinatedBeamSkill) {
            var hostiles = CoordinatedEmpowermentQuery
                    .hostileTargetsForCoordinatedPair(owner, 128.0, 8);
            var start = path.start();
            for (var hostile : hostiles) {
                if (!hostile.isAlive() || hostile.isRemoved()) continue;
                var targetCenter = hostile.getBoundingBox().getCenter();
                if (targetCenter.distanceToSqr(start) <= 1.0e-4) continue;
                var homingPath = new LinearSegment(start, targetCenter);
                var homingAttack = LinearReflectionResolver.resolve(level, homingPath, payload);
                LinearAttackExecutor.executeOutbound(level, homingAttack, payload);
            }
        }
        return Optional.of(attack);
    }

    private static OptionalDouble destroyPulseBlocks(ServerLevel level, ServerPlayer breaker, ServerPlayer owner,
                                                     LinearSegment segment, Pulse pulse) {
        var skill = pulse.skill();
        if (skill == Skills.MINING_BEAM.get()) {
            return OptionalDouble.of(MiningBeam.executeMiningSegment(level, segment, 0.25f, false, breaker, owner));
        }
        int miningLevel = SkillTuning.miningLevel(level, skill);
        if (hasMeltingSurface(skill)) {
            float radius = skill == Skills.PARTICLE_WAVE_CANNON.get() ? ParticleWaveCannon.terrainRadius(pulse.proficiencyMilestone()) : coreRadius(skill);
            return AcademyBeamEffects.tryBreakPath(level, breaker, segment.start(), segment.end(), radius,
                    miningLevel, false, true, true, false, null);
        }
        return OptionalDouble.of(LevelUtil.destroyBlocksAlongPath(level, segment.start(), segment.end(), 0.25f,
                miningLevel, false, true, true, false, breaker).getRight());
    }

    private static boolean allowsDamage(Skill skill, Entity target, LinearSegment segment) {
        return skill == Skills.PARTICLE_WAVE_CANNON.get() || !hasMeltingSurface(skill)
                || !(target instanceof LivingEntity living)
                || LivingErosion.allowsBeamDamage(living, segment.start(), segment.end(), coreRadius(skill));
    }

    private static float coreRadius(Skill skill) {
        return skill == Skills.PARTICLE_WAVE_CANNON.get() ? CANNON_CORE_RADIUS : PULSE_CORE_RADIUS;
    }

    private static void destroyProjectiles(ServerLevel level, LivingEntity owner, LinearSegment segment) {
        if (!segment.hasFiniteCoordinates()) return;
        var pointSegment = !(segment.lengthSqr() > 1.0e-12);
        for (var projectile : ViewTargetScanner.scanOrdered(level, owner, Projectile.class, segment.start(),
                pointSegment ? new Vec3(0.0, 1.0, 0.0) : segment.direction(), segment.length(),
                ViewTargetScanner.inflatedAabbSegment(0.125),
                candidate -> candidate.isAlive() && candidate.getOwner() != owner && (candidate.getOwner() == null
                        || (owner instanceof ServerPlayer player ? MeltdownerTargeting.canAffectNegatively(player, candidate.getOwner())
                        : !owner.isAlliedTo(candidate.getOwner()))))) {
            projectile.discard();
        }
    }

    public static void damageAlong(
            ServerLevel level,
            ServerPlayer player,
            Skill skill,
            Vec3 start,
            Vec3 end,
            float radius,
            float baseDamage,
            float maxHealthRatio,
            float abilityPower,
            float playerMultiplier,
            boolean radiationEnabled
    ) {
        var payload = createPayload(
                level,
                player,
                skill,
                radius,
                baseDamage,
                maxHealthRatio,
                abilityPower,
                playerMultiplier,
                radiationEnabled
        );
        var attack = LinearReflectionResolver.resolve(level, new LinearSegment(start, end), payload);
        LinearAttackExecutor.execute(level, attack, payload);
    }

    public static LinearAttackPayload createPayload(
            ServerLevel level,
            ServerPlayer player,
            Skill skill,
            float radius,
            float baseDamage,
            float maxHealthRatio,
            float abilityPower,
            float playerMultiplier,
            boolean radiationEnabled
    ) {
        return createPayload(
                level,
                player,
                skill,
                radius,
                baseDamage,
                maxHealthRatio,
                abilityPower,
                playerMultiplier,
                radiationEnabled,
                target -> target instanceof LivingEntity
        );
    }

    public static LinearAttackPayload createPayload(
            ServerLevel level,
            ServerPlayer player,
            Skill skill,
            float radius,
            float baseDamage,
            float maxHealthRatio,
            float abilityPower,
            float playerMultiplier,
            boolean radiationEnabled,
            Predicate<Entity> targetFilter
    ) {
        var source = SkillDamageSource.of(player, skill);
        return LinearAttackPayload.builder(player, skill, source, radius)
                .maximumHealthDamage(target -> target instanceof LivingEntity living
                        ? living.getMaxHealth() * Math.max(0.0f, maxHealthRatio) : 0.0f)
                .targetFilter(targetFilter)
                .segmentContact((target, segment) -> allowsDamage(skill, target, segment))
                .onSegmentHurt((target, segment) -> {
                    if (hasMeltingSurface(skill))
                        BeamMeltEffects.meltHit(level, target, segment.start(), segment.end(), coreRadius(skill));
                })
                .outboundTargetFilter(target -> MeltdownerTargeting.canAffectNegatively(player, target))
                .damage(target -> {
                    var living = target instanceof LivingEntity entity ? entity : null;
                    var marked = radiationEnabled
                            && living != null
                            && RadiationIntensify.isMarked(living, level.getGameTime());
                    var markMultiplier = Skills.RADIATION_INTENSIFY.get().hasProficiencyMilestone(player, 2)
                            ? 1.6f : RadiationIntensify.MARK_DAMAGE_MULTIPLIER;
                    return MeltdownerBeamDamage.calculatePowerScaledBase(
                            baseDamage,
                            maxHealthRatio,
                            living == null ? 0.0f : living.getMaxHealth(),
                            abilityPower,
                            playerMultiplier,
                            marked,
                            markMultiplier
                    );
                })
                .onHit((target, reflected, hurt) -> {
                    if (hurt && skill == Skills.PARTICLE_WAVE_CANNON.get()) {
                        SkillSounds.PARTICLE_WAVE_CANNON_BURN.pulse(player, target.position(), 6);
                    }
                    if (hurt && radiationEnabled && target instanceof LivingEntity living) {
                        RadiationIntensify.mark(player, living, level.getGameTime());
                    }
                })
                .build();
    }

    public static LinearAttackExecutor.ExecutionResult damageAlong(
            ServerLevel level,
            ResolvedLinearAttack attack,
            LinearAttackPayload payload
    ) {
        return LinearAttackExecutor.execute(level, attack, payload);
    }

    public static void destroyBlocksAlongSegment(
            ServerLevel level,
            LinearSegment segment,
            float radius,
            int miningLevel,
            boolean dropBlocks,
            boolean spawnParticles,
            boolean canBlock,
            ServerPlayer breaker
    ) {
        destroyBlocksAlongSegment(
                level,
                segment,
                radius,
                miningLevel,
                dropBlocks,
                spawnParticles,
                canBlock,
                breaker,
                null
        );
    }

    public static void destroyBlocksAlongSegment(
            ServerLevel level,
            LinearSegment segment,
            float radius,
            int miningLevel,
            boolean dropBlocks,
            boolean spawnParticles,
            boolean canBlock,
            ServerPlayer breaker,
            LevelUtil.@Nullable BlockDropHandler dropHandler
    ) {
        executeBlocksAlongSegment(
                level,
                segment,
                radius,
                miningLevel,
                dropBlocks,
                spawnParticles,
                canBlock,
                false,
                breaker,
                dropHandler
        );
    }

    public static double executeBlocksAlongSegment(
            ServerLevel level,
            LinearSegment segment,
            float radius,
            int miningLevel,
            boolean dropBlocks,
            boolean spawnParticles,
            boolean canBlock,
            boolean simulate,
            ServerPlayer breaker
    ) {
        return executeBlocksAlongSegment(
                level,
                segment,
                radius,
                miningLevel,
                dropBlocks,
                spawnParticles,
                canBlock,
                simulate,
                breaker,
                null
        );
    }

    public static double executeBlocksAlongSegment(
            ServerLevel level,
            LinearSegment segment,
            float radius,
            int miningLevel,
            boolean dropBlocks,
            boolean spawnParticles,
            boolean canBlock,
            boolean simulate,
            ServerPlayer breaker,
            LevelUtil.@Nullable BlockDropHandler dropHandler
    ) {
        var result = BeamMeltEffects.breakPath(level, breaker, segment.start(), segment.end(),
                radius, miningLevel, dropBlocks, spawnParticles, canBlock, simulate, dropHandler);
        return Mth.clamp(result, 0.0, segment.length());
    }

    public record Pulse(Skill skill, float baseDamage, float maxHealthRatio, float abilityPower,
                        float damageMultiplier, boolean powerScaledBase, boolean radiationEnabled,
                        boolean destroysBlocks, boolean destroysProjectiles, int proficiencyMilestone,
                        @Nullable UUID ignoredTarget) {
    }
}
