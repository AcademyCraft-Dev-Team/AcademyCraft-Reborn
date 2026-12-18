package org.academy.addon;

import org.academy.addon.registry.DarkmatterStateStore;
import org.academy.internal.server.world.level.storage.PlayerData;
import org.academy.internal.server.world.level.storage.WorldData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AddonSaveMigrationTest {
    private static final UUID PLAYER_ID = UUID.fromString("d96a465b-b8ca-4f14-a047-65289d9ae91c");

    @BeforeAll
    static void register() {
        DarkmatterStateStore.init();
    }

    @Test
    void legacyAliasesRetainSkillIds(@TempDir Path folder) throws IOException {
        var file = folder.resolve("world.json");
        Files.writeString(file, """
                {"players":{"%s":{"skillData":{
                  "academy:darkmatter_radiation":{"proficiency":1234.0},
                  "academy:precision_operation":{"proficiency":2345.0}
                }}}}
                """.formatted(PLAYER_ID));
        var skills = WorldData.getWorldData(file.toFile()).getPlayers().get(PLAYER_ID).getSkillDataMap();
        assertEquals(1234f, skills.get("academy:darkmatter_interference").getProficiency());
        assertEquals(2345f, skills.get("academy:wide_area_interference").getProficiency());
    }

    @Test
    void migratesLegacyStateOnce() {
        var player = WorldData.createGson().fromJson("""
                {"darkmatterState":{}}
                """, PlayerData.class);
        assertNotNull(player.getLegacyState("darkmatterState"));
        assertSame(DarkmatterStateStore.get(player), DarkmatterStateStore.get(player));
        assertNull(player.getLegacyState("darkmatterState"));
    }

    @Test
    void grantsGenerationToLegacyDarkmatterUsersAndPreservesMpForLedgerSplit(@TempDir Path folder) throws IOException {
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

        var file = folder.resolve("world.json");
        Files.writeString(file, json);
        var worldData = WorldData.getWorldData(file.toFile());

        var player = worldData.getPlayers().get(PLAYER_ID);
        var generation = player.getSkillDataMap().get("academy:darkmatter_generation");
        assertNotNull(generation);
        assertEquals(1750.0f, generation.getProficiency());
        assertEquals(20.0f, player.getCpData().getCurrMP());
        assertEquals(100.0f, player.getCpData().getMaxMP());
        assertNull(player.getLegacyState("darkmatterState"));
    }

}
