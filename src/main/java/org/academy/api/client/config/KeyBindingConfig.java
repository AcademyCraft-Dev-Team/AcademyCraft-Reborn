package org.academy.api.client.config;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import org.academy.api.client.input.InputSystem;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

public abstract class KeyBindingConfig {
    private static final Gson GSON = new Gson();

    @SerializedName("keyBindings")
    private final Map<String, JsonElement> keyBindings = new LinkedHashMap<>();
    @SerializedName("enabledBindings")
    private Map<String, Boolean> enabledBindings = new LinkedHashMap<>();
    @SerializedName("defaultMigrations")
    private Map<String, String> defaultMigrations = new LinkedHashMap<>();

    public InputSystem.KeyCombination getKeyBinding(String name, InputSystem.KeyCombination defaultConfig) {
        InputSystem.rememberDefaultKeyBinding(name, defaultConfig);
        var keyBinding = decodeKeyBinding(keyBindingMap().get(name));
        if (keyBinding == null) {
            setKeyBinding(name, defaultConfig);
            return defaultConfig;
        }
        migrateStoredKeyBinding(name, keyBinding);
        return keyBinding;
    }

    /**
     * Replaces bindings that still exactly match an obsolete default while preserving every
     * customized binding. The current default is also registered for the settings reset action.
     */
    public InputSystem.KeyCombination getKeyBindingMigratingDefaults(
            String name,
            InputSystem.KeyCombination defaultConfig,
            InputSystem.KeyCombination... obsoleteDefaults
    ) {
        var configured = getKeyBinding(name, defaultConfig);
        var migration = migrationFingerprint(defaultConfig, obsoleteDefaults);
        if (migration.equals(defaultMigrationMap().get(name))) return configured;
        for (var obsoleteDefault : obsoleteDefaults) {
            if (configured.equals(obsoleteDefault)) {
                configured = defaultConfig;
                setKeyBinding(name, configured);
                break;
            }
        }
        defaultMigrationMap().put(name, migration);
        return configured;
    }

    public InputSystem.@Nullable KeyCombination getKeyBinding(String name) {
        var keyBinding = decodeKeyBinding(keyBindingMap().get(name));
        if (keyBinding == null) return null;
        migrateStoredKeyBinding(name, keyBinding);
        return keyBinding;
    }

    public void copyLegacyKeyBinding(String name, String legacyName) {
        if (containsKeyBinding(name) || !containsKeyBinding(legacyName)) return;
        var legacy = getKeyBinding(legacyName);
        if (legacy != null) setKeyBinding(name, legacy);
    }

    public boolean containsKeyBinding(String name) {
        return keyBindingMap().containsKey(name);
    }

    public Map<String, InputSystem.KeyCombination> getKeyBindings() {
        var result = new LinkedHashMap<String, InputSystem.KeyCombination>();
        for (var name : keyBindingMap().keySet()) {
            var keyBinding = getKeyBinding(name);
            if (keyBinding != null) {
                result.put(name, keyBinding);
            }
        }
        return Map.copyOf(result);
    }

    public void setKeyBinding(String name, InputSystem.KeyCombination keyBinding) {
        keyBindingMap().put(name, GSON.toJsonTree(keyBinding));
    }

    public void removeKeyBinding(String name) {
        keyBindingMap().remove(name);
        enabledBindingMap().remove(name);
    }

    /**
     * Collapses legacy press/release rows into one maintained gesture while preserving the
     * player's physical key, modifiers and screen policy.
     */
    public InputSystem.KeyCombination getMaintainedKeyBinding(
            String name,
            InputSystem.KeyCombination defaultConfig,
            String... legacyNames
    ) {
        var configured = getKeyBinding(name);
        if (configured == null) {
            for (var legacyName : legacyNames) {
                configured = getKeyBinding(legacyName);
                if (configured != null) break;
            }
        }
        if (configured == null) configured = defaultConfig;
        configured = InputSystem.withAction(configured, InputSystem.ANY_ACTION);
        setKeyBinding(name, configured);
        for (var legacyName : legacyNames) removeKeyBinding(legacyName);
        InputSystem.rememberDefaultKeyBinding(name, InputSystem.withAction(defaultConfig, InputSystem.ANY_ACTION));
        return configured;
    }

    public boolean isKeyBindingEnabled(String name) {
        return enabledBindingMap().getOrDefault(name, true);
    }

    public void setKeyBindingEnabled(String name, boolean enabled) {
        enabledBindingMap().put(name, enabled);
    }

    private Map<String, JsonElement> keyBindingMap() {
        return keyBindings;
    }

    private Map<String, Boolean> enabledBindingMap() {
        return enabledBindings;
    }

    private Map<String, String> defaultMigrationMap() {
        return defaultMigrations;
    }

    private static String migrationFingerprint(
            InputSystem.KeyCombination defaultConfig,
            InputSystem.KeyCombination[] obsoleteDefaults
    ) {
        var values = new ArrayList<InputSystem.KeyCombination>();
        values.add(defaultConfig);
        Collections.addAll(values, obsoleteDefaults);
        return GSON.toJson(values);
    }

    private void migrateStoredKeyBinding(String name, InputSystem.KeyCombination keyBinding) {
        var stored = keyBindingMap().get(name);
        if (!isCurrentKeyBinding(stored)) {
            setKeyBinding(name, keyBinding);
        }
    }

    private static boolean isCurrentKeyBinding(@Nullable JsonElement element) {
        if (element == null || !element.isJsonObject()) return false;
        var object = element.getAsJsonObject();
        if (!object.has("type") || !object.has("keys")) return false;
        return !object.get("type").isJsonNull() && !object.get("keys").isJsonNull();
    }

    private static InputSystem.@Nullable KeyCombination decodeKeyBinding(@Nullable JsonElement element) {
        if (element == null || !element.isJsonObject()) return null;
        try {
            if (isCurrentKeyBinding(element)) {
                return GSON.fromJson(element, InputSystem.KeyCombination.class);
            }
            return decodeLegacyKeyBinding(element.getAsJsonObject());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static InputSystem.@Nullable KeyCombination decodeLegacyKeyBinding(JsonObject object) {
        if (!object.has("inputType") || !object.has("keyInfo") || !object.get("keyInfo").isJsonObject()) {
            return null;
        }

        var type = InputSystem.InputType.valueOf(object.get("inputType").getAsString());
        var keyInfo = object.getAsJsonObject("keyInfo");
        if (!keyInfo.has("inputs") || !keyInfo.get("inputs").isJsonArray() || !keyInfo.has("action")) {
            return null;
        }

        var keys = new LinkedHashSet<Integer>();
        for (var key : keyInfo.getAsJsonArray("inputs")) {
            keys.add(key.getAsInt());
        }

        var modifiers = InputSystem.ANY_MODIFIER;
        if (keyInfo.has("modifiers") && keyInfo.get("modifiers").isJsonArray()) {
            modifiers = 0;
            for (var modifier : keyInfo.getAsJsonArray("modifiers")) {
                var value = modifier.getAsInt();
                if (value == InputSystem.ANY_MODIFIER) {
                    modifiers = InputSystem.ANY_MODIFIER;
                    break;
                }
                modifiers |= value;
            }
        }

        var availableWhenScreen = object.has("availableWhenScreen")
                && object.get("availableWhenScreen").getAsBoolean();
        return new InputSystem.KeyCombination(
                type,
                keys,
                keyInfo.get("action").getAsInt(),
                modifiers,
                availableWhenScreen,
                false
        );
    }
}
