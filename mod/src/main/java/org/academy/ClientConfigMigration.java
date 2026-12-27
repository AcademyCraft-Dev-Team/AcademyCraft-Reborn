package org.academy;

import com.google.gson.*;
import org.academy.api.client.input.InputSystem;
import org.jspecify.annotations.Nullable;

import static org.lwjgl.glfw.GLFW.*;

final class ClientConfigMigration {
    private static final String INPUT_FORMAT = "inputKeyFormat";

    private ClientConfigMigration() {
    }

    static boolean migrate(JsonObject root) {
        var format = root.get(INPUT_FORMAT);
        if (format != null && (!format.isJsonPrimitive() || !format.getAsString().equals("sdl"))) return false;
        var regions = object(object(root, "hud_layout"), "regions");
        boolean oldLayout = regions.has("cp") && !regions.has("info");
        if (format != null) {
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
        root.addProperty(INPUT_FORMAT, "glfw");
        return true;
    }

    private static JsonObject object(JsonObject parent, String name) {
        var element = parent.get(name);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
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
        var converted = new JsonArray();
        for (var key : keys.getAsJsonArray()) {
            if (!isInteger(key)) return;
            int code = key.getAsInt();
            converted.add(mouse ? mouseButton(code) : keyCode(code));
        }
        binding.add("keys", converted);
        if (isInteger(modifiers) && modifiers.getAsInt() >= 0) {
            binding.addProperty("modifiers", modifiers(modifiers.getAsInt()));
        }
    }

    private static int mouseButton(int code) {
        return switch (code) {
            case 1 -> GLFW_MOUSE_BUTTON_LEFT;
            case 2 -> GLFW_MOUSE_BUTTON_MIDDLE;
            case 3 -> GLFW_MOUSE_BUTTON_RIGHT;
            case 4, 5, 6, 7, 8 -> code - 1;
            default -> code;
        };
    }

    private static int modifiers(int mask) {
        int result = modifier(mask, 0x0001, GLFW_MOD_SHIFT)
                | modifier(mask, 0x0040, GLFW_MOD_CONTROL)
                | modifier(mask, 0x0100, GLFW_MOD_ALT)
                | modifier(mask, 0x0400, GLFW_MOD_SUPER);
        if ((mask & 0x1000) != 0) result |= GLFW_MOD_NUM_LOCK;
        if ((mask & 0x2000) != 0) result |= GLFW_MOD_CAPS_LOCK;
        return result;
    }

    private static int modifier(int mask, int leftBit, int glfwMask) {
        boolean left = (mask & leftBit) != 0;
        boolean right = (mask & (leftBit << 1)) != 0;
        if (left && right) return glfwMask;
        if (!left && !right) return 0;
        return InputSystem.pinModifierSides(glfwMask, left ? InputSystem.SIDE_LEFT : InputSystem.SIDE_RIGHT);
    }

    private static int keyCode(int code) {
        if (code >= 4 && code <= 29) return GLFW_KEY_A + code - 4;
        if (code >= 30 && code <= 38) return GLFW_KEY_1 + code - 30;
        if (code >= 58 && code <= 69) return GLFW_KEY_F1 + code - 58;
        if (code >= 89 && code <= 97) return GLFW_KEY_KP_1 + code - 89;
        if (code >= 104 && code <= 115) return GLFW_KEY_F13 + code - 104;
        return switch (code) {
            case 39 -> GLFW_KEY_0;
            case 40 -> GLFW_KEY_ENTER;
            case 41 -> GLFW_KEY_ESCAPE;
            case 42 -> GLFW_KEY_BACKSPACE;
            case 43 -> GLFW_KEY_TAB;
            case 44 -> GLFW_KEY_SPACE;
            case 45 -> GLFW_KEY_MINUS;
            case 46 -> GLFW_KEY_EQUAL;
            case 47 -> GLFW_KEY_LEFT_BRACKET;
            case 48 -> GLFW_KEY_RIGHT_BRACKET;
            case 49 -> GLFW_KEY_BACKSLASH;
            case 50 -> GLFW_KEY_WORLD_1;
            case 51 -> GLFW_KEY_SEMICOLON;
            case 52 -> GLFW_KEY_APOSTROPHE;
            case 53 -> GLFW_KEY_GRAVE_ACCENT;
            case 54 -> GLFW_KEY_COMMA;
            case 55 -> GLFW_KEY_PERIOD;
            case 56 -> GLFW_KEY_SLASH;
            case 57 -> GLFW_KEY_CAPS_LOCK;
            case 70 -> GLFW_KEY_PRINT_SCREEN;
            case 71 -> GLFW_KEY_SCROLL_LOCK;
            case 72 -> GLFW_KEY_PAUSE;
            case 73 -> GLFW_KEY_INSERT;
            case 74 -> GLFW_KEY_HOME;
            case 75 -> GLFW_KEY_PAGE_UP;
            case 76 -> GLFW_KEY_DELETE;
            case 77 -> GLFW_KEY_END;
            case 78 -> GLFW_KEY_PAGE_DOWN;
            case 79 -> GLFW_KEY_RIGHT;
            case 80 -> GLFW_KEY_LEFT;
            case 81 -> GLFW_KEY_DOWN;
            case 82 -> GLFW_KEY_UP;
            case 83 -> GLFW_KEY_NUM_LOCK;
            case 84 -> GLFW_KEY_KP_DIVIDE;
            case 85 -> GLFW_KEY_KP_MULTIPLY;
            case 86 -> GLFW_KEY_KP_SUBTRACT;
            case 87 -> GLFW_KEY_KP_ADD;
            case 88 -> GLFW_KEY_KP_ENTER;
            case 98 -> GLFW_KEY_KP_0;
            case 99 -> GLFW_KEY_KP_DECIMAL;
            case 100 -> GLFW_KEY_WORLD_1;
            case 101 -> GLFW_KEY_MENU;
            case 103 -> GLFW_KEY_KP_EQUAL;
            case 136 -> GLFW_KEY_WORLD_2;
            case 224 -> GLFW_KEY_LEFT_CONTROL;
            case 225 -> GLFW_KEY_LEFT_SHIFT;
            case 226 -> GLFW_KEY_LEFT_ALT;
            case 227 -> GLFW_KEY_LEFT_SUPER;
            case 228 -> GLFW_KEY_RIGHT_CONTROL;
            case 229 -> GLFW_KEY_RIGHT_SHIFT;
            case 230 -> GLFW_KEY_RIGHT_ALT;
            case 231 -> GLFW_KEY_RIGHT_SUPER;
            default -> code;
        };
    }
}
