package org.academy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import org.jspecify.annotations.Nullable;

import static com.mojang.blaze3d.platform.InputConstants.*;
import static org.lwjgl.sdl.SDLScancode.*;

final class ClientConfigMigration {
    private static final String INPUT_FORMAT = "inputKeyFormat";

    private ClientConfigMigration() {
    }

    static boolean migrate(JsonObject root) {
        if (root.has(INPUT_FORMAT)) return false;
        var regions = object(object(root, "hud_layout"), "regions");
        boolean oldLayout = regions.has("cp") && !regions.has("info");
        if (oldLayout || hasGlfwBindings(root)) {
            for (var section : root.entrySet()) {
                if (!section.getValue().isJsonObject()) continue;
                var config = section.getValue().getAsJsonObject();
                for (var binding : object(config, "keyBindings").entrySet()) {
                    migrateBinding(binding.getValue());
                }
                for (var migration : object(config, "defaultMigrations").entrySet()) {
                    var fingerprint = migration.getValue();
                    if (!fingerprint.isJsonPrimitive() || !fingerprint.getAsJsonPrimitive().isString()) continue;
                    try {
                        var defaults = JsonParser.parseString(fingerprint.getAsString());
                        if (!defaults.isJsonArray()) continue;
                        defaults.getAsJsonArray().forEach(ClientConfigMigration::migrateBinding);
                        migration.setValue(new com.google.gson.JsonPrimitive(defaults.toString()));
                    } catch (JsonSyntaxException ignored) {
                        continue;
                    }
                }
            }
        }
        if (oldLayout) regions.add("info", regions.get("cp").deepCopy());
        root.addProperty(INPUT_FORMAT, "sdl");
        return true;
    }

    private static JsonObject object(JsonObject parent, String name) {
        var element = parent.get(name);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
    }

    private static boolean hasGlfwBindings(JsonObject root) {
        var hud = object(object(root, "ability_system"), "keyBindings");
        int matches = 0;
        if (matchesKey(hud, "activate_ability_hud", 'V')) matches++;
        if (matchesKey(hud, "academy_ability_hud_wheel_up", 'Z')) matches++;
        if (matchesKey(hud, "academy_ability_hud_wheel_down", 'X')) matches++;
        if (matchesKey(hud, "academy_ability_hud_release_selected", 'C')) matches++;
        if (matches >= 2) return true;
        for (var section : root.entrySet()) {
            if (!section.getValue().isJsonObject()) continue;
            var bindings = object(section.getValue().getAsJsonObject(), "keyBindings");
            for (var entry : bindings.entrySet()) {
                var binding = object(bindings, entry.getKey());
                var keys = binding.get("keys");
                if (keys == null || !keys.isJsonArray()) continue;
                for (var key : keys.getAsJsonArray()) {
                    if (!isInteger(key)) continue;
                    int code = key.getAsInt();
                    if (isMouse(binding) ? code == 0 : code >= 256 && code <= 348) return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesKey(JsonObject bindings, String name, int code) {
        var binding = object(bindings, name);
        var keys = binding.get("keys");
        if (isMouse(binding) || keys == null || !keys.isJsonArray() || keys.getAsJsonArray().size() != 1) return false;
        var key = keys.getAsJsonArray().get(0);
        return isInteger(key) && key.getAsInt() == code;
    }

    private static boolean isInteger(@Nullable JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && value.getAsDouble() == value.getAsInt();
    }

    private static boolean isMouse(JsonObject binding) {
        var type = binding.get("type");
        return type != null && type.isJsonPrimitive() && type.getAsString().equals("MOUSE");
    }

    private static void migrateBinding(JsonElement element) {
        if (!element.isJsonObject()) return;
        var binding = element.getAsJsonObject();
        var type = binding.get("type");
        var keys = binding.get("keys");
        if (type == null || !type.isJsonPrimitive() || keys == null || !keys.isJsonArray()) return;
        boolean mouse = isMouse(binding);
        if (!mouse && !type.getAsString().equals("KEYBOARD")) return;
        var modifiers = binding.get("modifiers");
        if (isInteger(modifiers) && modifiers.getAsInt() > 63) return;
        var converted = new com.google.gson.JsonArray();
        for (var key : keys.getAsJsonArray()) {
            if (!isInteger(key)) return;
            int code = key.getAsInt();
            if (!mouse && code >= KEY_A && code < 32) return;
            converted.add(mouse ? mouseButton(code) : scanCode(code));
        }
        binding.add("keys", converted);
        if (isInteger(modifiers) && modifiers.getAsInt() >= 0) {
            binding.addProperty("modifiers", modifiers(modifiers.getAsInt()));
        }
    }

    private static int mouseButton(int code) {
        return switch (code) {
            case 0 -> MOUSE_BUTTON_LEFT;
            case 1 -> MOUSE_BUTTON_RIGHT;
            case 2 -> MOUSE_BUTTON_MIDDLE;
            case 3, 4, 5, 6, 7 -> code + 1;
            default -> code;
        };
    }

    private static int modifiers(int mask) {
        int result = 0;
        if ((mask & 1) != 0) result |= MOD_SHIFT;
        if ((mask & 2) != 0) result |= MOD_CONTROL;
        if ((mask & 4) != 0) result |= MOD_ALT;
        if ((mask & 8) != 0) result |= MOD_SUPER;
        if ((mask & 16) != 0) result |= MOD_CAPS_LOCK;
        if ((mask & 32) != 0) result |= MOD_NUM_LOCK;
        return result;
    }

    private static int scanCode(int code) {
        if (code >= 'A' && code <= 'Z') return KEY_A + code - 'A';
        if (code >= '1' && code <= '9') return KEY_1 + code - '1';
        if (code >= 290 && code <= 301) return KEY_F1 + code - 290;
        if (code >= 302 && code <= 313) return KEY_F13 + code - 302;
        if (code >= 321 && code <= 329) return KEY_NUMPAD1 + code - 321;
        return switch (code) {
            case 32 -> KEY_SPACE;
            case 39 -> KEY_APOSTROPHE;
            case 44 -> KEY_COMMA;
            case 45 -> KEY_MINUS;
            case 46 -> KEY_PERIOD;
            case 47 -> KEY_SLASH;
            case 48 -> KEY_0;
            case 59 -> KEY_SEMICOLON;
            case 61 -> KEY_EQUALS;
            case 91 -> KEY_LBRACKET;
            case 92 -> KEY_BACKSLASH;
            case 93 -> KEY_RBRACKET;
            case 96 -> KEY_GRAVE;
            case 161 -> SDL_SCANCODE_NONUSBACKSLASH;
            case 162 -> SDL_SCANCODE_INTERNATIONAL2;
            case 256 -> KEY_ESCAPE;
            case 257 -> KEY_RETURN;
            case 258 -> KEY_TAB;
            case 259 -> KEY_BACKSPACE;
            case 260 -> KEY_INSERT;
            case 261 -> KEY_DELETE;
            case 262 -> KEY_RIGHT;
            case 263 -> KEY_LEFT;
            case 264 -> KEY_DOWN;
            case 265 -> KEY_UP;
            case 266 -> KEY_PAGEUP;
            case 267 -> KEY_PAGEDOWN;
            case 268 -> KEY_HOME;
            case 269 -> KEY_END;
            case 280 -> KEY_CAPSLOCK;
            case 281 -> KEY_SCROLLLOCK;
            case 282 -> KEY_NUMLOCK;
            case 283 -> KEY_PRINTSCREEN;
            case 284 -> KEY_PAUSE;
            case 320 -> KEY_NUMPAD0;
            case 330 -> SDL_SCANCODE_KP_PERIOD;
            case 331 -> SDL_SCANCODE_KP_DIVIDE;
            case 332 -> KEY_MULTIPLY;
            case 333 -> SDL_SCANCODE_KP_MINUS;
            case 334 -> KEY_ADD;
            case 335 -> KEY_NUMPADENTER;
            case 336 -> KEY_NUMPADEQUALS;
            case 340 -> KEY_LSHIFT;
            case 341 -> KEY_LCONTROL;
            case 342 -> KEY_LALT;
            case 343 -> KEY_LGUI;
            case 344 -> KEY_RSHIFT;
            case 345 -> KEY_RCONTROL;
            case 346 -> KEY_RALT;
            case 347 -> KEY_RGUI;
            case 348 -> SDL_SCANCODE_APPLICATION;
            default -> code;
        };
    }
}
