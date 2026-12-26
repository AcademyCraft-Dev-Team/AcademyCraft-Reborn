package org.academy.internal.common.ability.meltdowner.targeting;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.server.team.TeamRelations;
import org.jspecify.annotations.Nullable;

public final class MeltdownerTargeting {
    private MeltdownerTargeting() {
    }

    public static boolean canAffectNegatively(ServerPlayer attacker, @Nullable Entity target) {
        if (target == null || target == attacker) return false;
        if (target instanceof MisakaSisterEntity sister
                && FriendlyFireSetting.shouldPrevent(attacker, sister)) return false;
        if (PvpSetting.shouldPrevent(attacker, target)) return false;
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
