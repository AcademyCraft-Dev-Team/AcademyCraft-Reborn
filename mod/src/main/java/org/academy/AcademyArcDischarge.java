package org.academy;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.internal.common.ability.electromaster.arc.ElectromasterArcTargeting;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.server.ability.ElectromasterGraphEffects;
import org.academy.internal.server.team.TeamRelations;
import org.jspecify.annotations.Nullable;

public final class AcademyArcDischarge {
    private AcademyArcDischarge() {
    }

    public static boolean fire(LivingEntity caster, @Nullable LivingEntity target, Skill skill, float damage) {
        if (!(caster.level() instanceof ServerLevel level) || target == null
                || target.level() != level || !caster.isAlive() || !target.isAlive()
                || caster == target || !Float.isFinite(damage) || damage <= 0
                || !ElectromasterArcTargeting.canDamageAlongArc(target)
                || TeamRelations.areAllied(caster, target)
                || caster instanceof ServerPlayer player && FriendlyFireSetting.shouldPrevent(player, target)) {
            return false;
        }
        var start = caster.position().add(0, caster.getEyeHeight() * 0.8, 0);
        var end = target.getBoundingBox().getCenter();
        if (!EntityAbilityService.clearSightline(level, start, end)) return false;
        ElectromasterGraphEffects.spawnBolt(level, start, end, ElectromasterGraphEffects.BoltStyle.ARC);
        caster.playSound(SoundEvents.ARC_WEAK.get(), 1, 1);
        return target.hurtServer(level, SkillDamageSource.of(caster, skill, DamageTypes.ELECTRO_DAMAGE).withElectricalChargePoints(1), damage);
    }
}
