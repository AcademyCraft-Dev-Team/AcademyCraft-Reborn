package org.academy.api.server.ability.meltdowner;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.server.vfx.SkillVfxRuntime;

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
            level.playSound(null, caster, SoundEvents.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get(),
                    SoundSource.PLAYERS, 1.0f, 1.0f);
            var eye = caster.getEyePosition();
            var distance = eye.distanceTo(end);
            if (distance > 1.0e-6) {
                var forward = Math.min(1.75, distance * 0.5);
                var origin = eye.lerp(end, forward / distance).add(0, -0.25 * forward, 0);
                SkillVfxRuntime.emitBeamFlash(level, origin, end);
            }
        }
        return target.isRemoved();
    }
}
