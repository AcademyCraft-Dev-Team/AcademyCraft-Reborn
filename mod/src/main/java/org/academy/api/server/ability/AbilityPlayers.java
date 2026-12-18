package org.academy.api.server.ability;

import org.academy.api.common.ability.AbilityCategory;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public interface AbilityPlayers {
    AbilityCategory getPlayerAbilityCategory(UUID uuid);

    @Nullable AbilityPlayerData getData(UUID playerUUID);
}
