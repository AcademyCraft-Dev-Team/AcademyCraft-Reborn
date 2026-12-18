package org.academy.api.server.ability.electromaster;

import org.academy.AcademyArcDischarge;

import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;

public final class ArcDischarge {
    private ArcDischarge() {}

    public static boolean fire(LivingEntity caster, LivingEntity target, Skill skill, float damage) {
        return AcademyArcDischarge.fire(caster, target, skill, damage);
    }
}
