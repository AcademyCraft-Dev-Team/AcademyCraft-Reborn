package org.academy.api.server.ability;

import java.util.Map;
import java.util.UUID;

public interface AbilitySave {
    Map<UUID, ? extends AbilityPlayerData> getPlayers();
}
