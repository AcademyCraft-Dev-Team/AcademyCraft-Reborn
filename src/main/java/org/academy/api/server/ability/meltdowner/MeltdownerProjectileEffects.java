package org.academy.api.server.ability.meltdowner;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;

/** Paid effect shared by the shield and precise projectile targeting. */
public final class MeltdownerProjectileEffects {
    private MeltdownerProjectileEffects() {
    }

    public static boolean canDissolve(LivingEntity caster, Projectile target) {
        return caster.isAlive() && target.isAlive() && !target.isRemoved()
                && caster.level() == target.level() && target.getOwner() != caster;
    }

    public static boolean dissolve(LivingEntity caster, Projectile target, boolean beam) {
        if (!(caster.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !canDissolve(caster, target)) return false;
        var end = target.position();
        target.discard();
        if (target.isRemoved() && beam) {
            var start = caster.getEyePosition();
            var delta = end.subtract(start);
            int samples = Math.clamp((int) Math.ceil(delta.length() * 4), 1, 48);
            for (int index = 1; index <= samples; index++) {
                var point = start.add(delta.scale((double) index / samples));
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, point.x, point.y, point.z, 1, 0, 0, 0, 0);
            }
        }
        return target.isRemoved();
    }
}
