package org.academy.internal.common.ability.darkmatter.damage;

import org.academy.api.server.ability.CoordinatedEmpowermentQuery;
import org.academy.internal.common.ability.darkmatter.targeting.DarkmatterTargeting;


import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.LawDetonationDamageSource;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.api.server.ability.AbilitySystemServer;
import org.jspecify.annotations.Nullable;

/**
 * Short-lived server-side abnormal-law mark shared by Cut, Disassemble and Interference.
 */
public final class DarkmatterLawMark {
    private static final String EFFECT = "abnormal_law";

    private DarkmatterLawMark() {
    }

    public static void apply(ServerPlayer owner, LivingEntity target, float betaPower, int durationTicks) {
        apply((LivingEntity) owner, target, betaPower, durationTicks);
    }

    public static void apply(@Nullable LivingEntity owner, @Nullable LivingEntity target, float betaPower, int durationTicks) {
        if (owner == null || target == null || !(betaPower > 0.0f) || durationTicks <= 0) return;
        boolean coordinated = owner instanceof ServerPlayer player
                && CoordinatedEmpowermentQuery.isCoordinated(player);
        TimedSkillEffectRuntime.put(
                owner,
                target.getUUID(),
                Skills.DARKMATTER_CUT.get(),
                EFFECT,
                coordinated ? (int) Math.ceil(durationTicks * 1.5) : durationTicks,
                Math.max(0.0f, coordinated ? betaPower * 2.0f : betaPower));
    }

    /**
     * Returns the armor-bypassing detonation damage and consumes a matching, unexpired mark.
     */
    public static float detonate(@Nullable ServerPlayer owner, @Nullable LivingEntity target) {
        if (owner == null || target == null) return 0.0f;
        float damage = TimedSkillEffectRuntime.consume(
                        owner.getUUID(),
                        target.getUUID(),
                        Skills.DARKMATTER_CUT.get(),
                        EFFECT,
                        target.level().getGameTime())
                .map(entry -> 1.0f + 0.8f * entry.value())
                .orElse(0.0f);
                if (damage > 0.0f) {
                    var system = AbilitySystemServer.getSystem(owner);
                    if (system != null) damage *= system.getPlayerDamageMultiplier(owner.getUUID());
                    SkillSounds.DARKMATTER_CUT_BURST.pulse(owner, target.position(), 4);
                }
                return damage;
    }

    /** Resolves mark and exposure detonations at CTA health-write strength, retaining their skill. */
    public static boolean damageDetonation(LivingEntity target,
                                           SkillDamageSource source,
                                           float amount) {
        return damageDetonation(target, source, amount, 0.0f);
    }

    public static boolean damageDetonation(LivingEntity target,
                                           SkillDamageSource source,
                                           float amount,
                                           float maximumHealthPart) {
        if (!DarkmatterTargeting.isDarkmatterDamage(source) || DarkmatterTargeting.isNetworkMember(target)) return false;
        ServerPlayer owner = source.getEntity() instanceof ServerPlayer player ? player : null;
        boolean coordinated = owner != null
                && CoordinatedEmpowermentQuery.isCoordinated(owner);
        if (owner != null && !DarkmatterTargeting.isAttackableBy(owner, target)) return false;
        if (DarkmatterTargeting.areAllied(source.getEntity(), target)) return false;
        if (coordinated && CoordinatedEmpowermentQuery.isCoordinatedAlly(owner, target)) {
            return false;
        }
        var detonation = new LawDetonationDamageSource(source);
        float finalAmount = coordinated ? amount * 1.35f : amount;
        boolean applied = DamageComposition.withMaximumHealthPart(target, detonation, maximumHealthPart,
                () -> SkillDamageUtil.applyVerifiedTrueHealth(target, detonation, finalAmount));
        if (applied && coordinated) {
            var center = target.getBoundingBox().getCenter();
            for (var nearby : owner.level().getEntitiesOfClass(LivingEntity.class,
                    target.getBoundingBox().inflate(4.5),
                    e -> e != owner && e != target && e.isAlive() && !e.isRemoved()
                            && e.getBoundingBox().getCenter().distanceToSqr(center) <= 20.25
                            && !DarkmatterTargeting.isNetworkMember(e)
                            && DarkmatterTargeting.isAttackableBy(owner, e)
                            && !DarkmatterTargeting.areAllied(owner, e)
                            && !CoordinatedEmpowermentQuery.isCoordinatedAlly(owner, e))) {
                SkillDamageUtil.applyVerifiedTrueHealth(nearby, detonation, finalAmount * 0.5f);
            }
        }
        return applied;
    }

    public static boolean isMarkedBy(@Nullable ServerPlayer owner, @Nullable LivingEntity target) {
        return owner != null && target != null && TimedSkillEffectRuntime.get(
                owner.getUUID(),
                target.getUUID(),
                Skills.DARKMATTER_CUT.get(),
                EFFECT,
                target.level().getGameTime()).isPresent();
    }
}
