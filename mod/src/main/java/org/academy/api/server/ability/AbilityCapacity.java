package org.academy.api.server.ability;

import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.Skill;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.UUID;

public interface AbilityCapacity {
    AbilityResourceAccount resourceAccount(ServerPlayer player, Skill skill, int iterationPoints);

    boolean replacePermanentOccupationsAndTryOccupation(UUID uuid, Map<Skill, Float> permanentAmounts, @Nullable Skill timedSkill, float timedAmount, int iterationTicks);

    int getLevel(UUID uuid);

    float getAbilityPowerMultiplier(UUID uuid);
}
