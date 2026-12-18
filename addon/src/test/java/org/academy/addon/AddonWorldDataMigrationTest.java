package org.academy.addon;

import org.academy.internal.server.world.level.storage.*;

import org.academy.addon.registry.DarkmatterStateStore;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AddonWorldDataMigrationTest {
    private static final UUID PLAYER_ID = UUID.fromString("d96a465b-b8ca-4f14-a047-65289d9ae91c");

    @Test
    void grantsGenerationToLegacyDarkmatterUsersAndPreservesMpForLedgerSplit() {
        var json = """
                {
                  "players": {
                    "d96a465b-b8ca-4f14-a047-65289d9ae91c": {
                      "abilityCategory": "academy:darkmatter",
                      "skillData": {
                        "academy:darkmatter_shaping": {
                          "proficiency": 1750.0,
                          "enabled": true
                        }
                      },
                      "cpData": {
                        "maxCP": 500.0,
                        "availableCP": 400.0,
                        "currMP": 20.0,
                        "maxMP": 100.0
                      }
                    }
                  }
                }
                """;

        var worldData = WorldData.createGson().fromJson(json, WorldData.class);
        var player = worldData.getPlayers().get(PLAYER_ID);
        assertEquals(20.0f, player.getCpData().getCurrMP());
        assertEquals(100.0f, player.getCpData().getMaxMP());
        assertEquals(25, DarkmatterStateStore.get(player).getAlphaPoints(1));
    }
}
