package org.academy.api.server.ability.meltdowner;

import org.academy.AcademyProjectileEffects;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;

public final class MeltdownerProjectileEffects {
    private MeltdownerProjectileEffects() {}

    public static boolean canDissolve(LivingEntity caster, Projectile target) {
        return AcademyProjectileEffects.canDissolve(caster, target);
    }

    public static boolean dissolve(LivingEntity caster, Projectile target, boolean beam) {
        return AcademyProjectileEffects.dissolve(caster, target, beam);
    }
}
