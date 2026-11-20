package org.academy.api.common.misaka;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.world.damagesource.PvpSetting;

import java.util.Comparator;
import java.util.List;

/** Shared head-lock selection rules. The caller owns energy, compute and permission checks. */
public final class EquipmentTargeting {
    private EquipmentTargeting() {
    }

    public static Vec3 headPosition(LivingEntity target) {
        return target.getEyePosition();
    }

    public static boolean canLock(LivingEntity subject, LivingEntity target, double range) {
        if (target == subject || !subject.isAlive() || !target.isAlive() || target.isSpectator()
                || (subject instanceof Player observer ? target.isInvisibleTo(observer) : target.isInvisible())
                || subject.isAlliedTo(target) || target.isAlliedTo(subject)
                || subject.distanceToSqr(target) > range * range || !subject.hasLineOfSight(target)) return false;
        if (subject instanceof Player player && target instanceof Player other) {
            return !other.isCreative() && player.canHarmPlayer(other)
                    && PvpSetting.protectionReason(player, other) == PvpSetting.ProtectionReason.NONE;
        }
        return target.isAttackable();
    }

    public static List<LivingEntity> candidates(LivingEntity subject, double range) {
        return candidates(subject, range, subject.getLookAngle());
    }

    public static List<LivingEntity> candidates(LivingEntity subject, double range, Vec3 look) {
        var eye = subject.getEyePosition();
        return subject.level().getEntitiesOfClass(LivingEntity.class, subject.getBoundingBox().inflate(range),
                        target -> canLock(subject, target, range)
                                && headPosition(target).subtract(eye).normalize().dot(look) >= 0.34)
                .stream().sorted(Comparator.<LivingEntity>comparingDouble(target ->
                        -headPosition(target).subtract(eye).normalize().dot(look))
                        .thenComparingDouble(subject::distanceToSqr).thenComparingInt(LivingEntity::getId)).toList();
    }
}
