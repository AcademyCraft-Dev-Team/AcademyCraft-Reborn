package org.academy.internal.common.ability.meltdowner.targeting;

import org.academy.internal.common.ability.meltdowner.Meltdowner;


import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.academy.api.server.team.TeamRelations;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.jspecify.annotations.Nullable;

/** Centralizes Meltdowner target eligibility without bypassing the friendly-fire setting. */
public final class MeltdownerTargeting {
    private MeltdownerTargeting() {
    }

    public static boolean canAffectNegatively(ServerPlayer attacker, @Nullable Entity target) {
        if (attacker == null || target == null || target == attacker) return false;
        if (PvpSetting.shouldPrevent(attacker, target)) return false;
        if (target instanceof LivingEntity living && FriendlyFireSetting.shouldPrevent(attacker, living)) return false;
        return allowsTarget(
                TeamRelations.areAllied(attacker, target),
                target instanceof Player,
                FriendlyFireSetting.isFriendlyFireEnabled(attacker)
        );
    }

    static boolean allowsTarget(boolean allied, boolean playerTarget, boolean friendlyFireEnabled) {
        return !allied || playerTarget && friendlyFireEnabled;
    }
}
