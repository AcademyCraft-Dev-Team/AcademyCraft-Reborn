package org.academy.addon.common.darkmatter.damage;

import org.academy.addon.registry.AddonSkills;

import org.academy.addon.common.darkmatter.targeting.DarkmatterTargeting;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.LawDetonationDamageSource;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;

public final class DarkmatterLawMark {
    private static final String EFFECT = "abnormal_law";

    private DarkmatterLawMark() {
    }

    public static void apply(ServerPlayer owner, LivingEntity target, float betaPower, int durationTicks) {
        apply((LivingEntity) owner, target, betaPower, durationTicks);
    }

    public static void apply(LivingEntity owner, LivingEntity target, float betaPower, int durationTicks) {
        if (owner == null || target == null || !(betaPower > 0.0f) || durationTicks <= 0) return;
        TimedSkillEffectRuntime.put(
                owner,
                target.getUUID(),
                AddonSkills.DARKMATTER_CUT.get(),
                EFFECT,
                durationTicks,
                Math.max(0.0f, betaPower));
    }

    public static float detonate(ServerPlayer owner, LivingEntity target) {
        if (owner == null || target == null) return 0.0f;
        return TimedSkillEffectRuntime.consume(
                        owner.getUUID(),
                        target.getUUID(),
                        AddonSkills.DARKMATTER_CUT.get(),
                        EFFECT,
                        target.level().getGameTime())
                .map(entry -> 1.0f + 0.8f * entry.value())
                .orElse(0.0f);
    }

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
        if (source.getEntity() instanceof ServerPlayer owner && !DarkmatterTargeting.isAttackableBy(owner, target)) return false;
        if (DarkmatterTargeting.areAllied(source.getEntity(), target)) return false;
        var detonation = new LawDetonationDamageSource(source);
        return DamageComposition.withMaximumHealthPart(target, detonation, maximumHealthPart,
                () -> SkillDamageUtil.applyVerifiedTrueHealth(target, detonation, amount));
    }

    public static boolean isMarkedBy(ServerPlayer owner, LivingEntity target) {
        return owner != null && target != null && TimedSkillEffectRuntime.get(
                owner.getUUID(),
                target.getUUID(),
                AddonSkills.DARKMATTER_CUT.get(),
                EFFECT,
                target.level().getGameTime()).isPresent();
    }
}
