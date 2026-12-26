package org.academy;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClientConfigMigrationTest {
    @Test
    void migratesKeysModifiersAndLayoutOnce() {
        var config = JsonParser.parseString("""
                {
                  "ability_system":{"keyBindings":{
                    "academy_ability_hud_wheel_up":{"type":"KEYBOARD","keys":[90],"action":1,"modifiers":0},
                    "academy_ability_hud_wheel_down":{"type":"KEYBOARD","keys":[88],"action":1,"modifiers":0},
                    "academy_ability_hud_release_selected":{"type":"KEYBOARD","keys":[67],"action":-1,"modifiers":0}
                  }},
                  "custom":{"keyBindings":{
                    "pair":{"type":"KEYBOARD","keys":[65,258],"action":0,"modifiers":7},
                    "right":{"type":"MOUSE","keys":[1],"action":1,"modifiers":-1},
                    "unbound":{"type":"KEYBOARD","keys":[],"unbound":true}
                  }},
                  "hud_layout":{"regions":{"cp":{"translateX":37,"translateY":16,"scaleXY":1.5,"hidden":true}}}
                }
                """).getAsJsonObject();
        assertTrue(ClientConfigMigration.migrate(config));
        var keys = config.getAsJsonObject("ability_system").getAsJsonObject("keyBindings");
        assertEquals(InputConstants.KEY_Z, keys.getAsJsonObject("academy_ability_hud_wheel_up").getAsJsonArray("keys").get(0).getAsInt());
        assertEquals(InputConstants.KEY_X, keys.getAsJsonObject("academy_ability_hud_wheel_down").getAsJsonArray("keys").get(0).getAsInt());
        var release = keys.getAsJsonObject("academy_ability_hud_release_selected");
        assertEquals(InputConstants.KEY_C, release.getAsJsonArray("keys").get(0).getAsInt());
        assertEquals(-1, release.get("action").getAsInt());
        var custom = config.getAsJsonObject("custom").getAsJsonObject("keyBindings");
        var pair = custom.getAsJsonObject("pair");
        assertEquals(InputConstants.KEY_A, pair.getAsJsonArray("keys").get(0).getAsInt());
        assertEquals(InputConstants.KEY_TAB, pair.getAsJsonArray("keys").get(1).getAsInt());
        assertEquals(InputConstants.MOD_SHIFT | InputConstants.MOD_CONTROL | InputConstants.MOD_ALT, pair.get("modifiers").getAsInt());
        var mouse = custom.getAsJsonObject("right");
        assertEquals(InputConstants.MOUSE_BUTTON_RIGHT, mouse.getAsJsonArray("keys").get(0).getAsInt());
        assertEquals(-1, mouse.get("modifiers").getAsInt());
        assertTrue(custom.getAsJsonObject("unbound").get("unbound").getAsBoolean());
        var regions = config.getAsJsonObject("hud_layout").getAsJsonObject("regions");
        assertEquals(regions.get("cp"), regions.get("info"));
        var migrated = config.deepCopy();
        assertFalse(ClientConfigMigration.migrate(config));
        assertEquals(migrated, config);
    }

    @Test
    void keepsCurrentLayoutAndUnversionedSdlBindings() {
        var config = JsonParser.parseString("""
                {
                  "ability_system":{"keyBindings":{
                    "custom":{"type":"KEYBOARD","keys":[90],"modifiers":0},
                    "mouse":{"type":"MOUSE","keys":[1],"modifiers":768}
                  }},
                  "hud_layout":{"regions":{"cp":{"translateX":37},"info":{"translateX":8}}}
                }
                """).getAsJsonObject();
        var original = config.deepCopy();
        ClientConfigMigration.migrate(config);
        assertEquals(original.get("ability_system"), config.get("ability_system"));
        assertEquals(original.get("hud_layout"), config.get("hud_layout"));
    }
}
