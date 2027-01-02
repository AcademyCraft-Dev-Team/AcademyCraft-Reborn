package org.academy.api.server.ability.meltdowner;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import org.academy.AcademyProjectileEffects;

public final class MeltdownerProjectileEffects {
    private MeltdownerProjectileEffects() {
    }

    public static boolean canDissolve(LivingEntity caster, Projectile target) {
        return AcademyProjectileEffects.canDissolve(caster, target);
    }

    public static boolean dissolve(LivingEntity caster, Projectile target, boolean beam) {
        return AcademyProjectileEffects.dissolve(caster, target, beam);
    }
}
