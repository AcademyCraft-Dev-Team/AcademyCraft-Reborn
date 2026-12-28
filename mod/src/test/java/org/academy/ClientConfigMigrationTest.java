package org.academy;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import org.academy.api.client.input.InputSystem;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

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
        assertEquals(GLFW.GLFW_MOD_SHIFT | GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT, pair.get("modifiers").getAsInt());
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
    void restoresTaggedSdlBindingsAndDefaultFingerprints() {
        var config = JsonParser.parseString("""
                {
                  "inputKeyFormat":"sdl",
                  "custom":{"keyBindings":{
                    "pair":{"type":"KEYBOARD","keys":[4,43,225,104],"modifiers":195},
                    "left":{"type":"MOUSE","keys":[1],"modifiers":256},
                    "mouse":{"type":"MOUSE","keys":[2,3,4],"modifiers":-1}
                  }}
                }
                """).getAsJsonObject();
        var section = config.getAsJsonObject("custom");
        var keys = section.getAsJsonObject("keyBindings");
        var fingerprints = new JsonObject();
        fingerprints.addProperty("pair", "[" + keys.get("pair") + "]");
        section.add("defaultMigrations", fingerprints);
        assertTrue(ClientConfigMigration.migrate(config));
        assertEquals("glfw", config.get("inputKeyFormat").getAsString());
        assertEquals("[65,258,340,302]", keys.getAsJsonObject("pair").getAsJsonArray("keys").toString());
        assertEquals(GLFW.GLFW_MOD_SHIFT | GLFW.GLFW_MOD_CONTROL, keys.getAsJsonObject("pair").get("modifiers").getAsInt());
        assertEquals("[0]", keys.getAsJsonObject("left").getAsJsonArray("keys").toString());
        assertEquals(InputSystem.pinModifierSides(GLFW.GLFW_MOD_ALT, InputSystem.SIDE_LEFT),
                keys.getAsJsonObject("left").get("modifiers").getAsInt());
        assertEquals("[2,1,3]", keys.getAsJsonObject("mouse").getAsJsonArray("keys").toString());
        assertEquals(-1, keys.getAsJsonObject("mouse").get("modifiers").getAsInt());
        assertEquals("[" + keys.get("pair") + "]", fingerprints.get("pair").getAsString());
        assertFalse(ClientConfigMigration.migrate(config));
    }

    @Test
    void keepsCurrentLayoutAndUnversionedBindings() {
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
