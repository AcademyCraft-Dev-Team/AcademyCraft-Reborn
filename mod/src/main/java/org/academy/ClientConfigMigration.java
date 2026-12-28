package org.academy;

import com.google.gson.*;
import org.academy.internal.client.util.GlfwKeyMapping;
import org.jspecify.annotations.Nullable;

import static com.mojang.blaze3d.platform.InputConstants.*;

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
                        migration.setValue(new JsonPrimitive(defaults.toString()));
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
        var converted = new JsonArray();
        for (var key : keys.getAsJsonArray()) {
            if (!isInteger(key)) return;
            int code = key.getAsInt();
            if (!mouse && code >= KEY_A && code < 32) return;
            converted.add(mouse ? mouseButton(code) : GlfwKeyMapping.scanCode(code, code));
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
}
