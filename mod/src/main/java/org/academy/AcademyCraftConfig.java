package org.academy;

import com.google.gson.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.Util;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.util.UncheckedUtil;
import org.slf4j.Logger;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class AcademyCraftConfig {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final Map<String, TypeHandler<?>> HANDLER_MAP = new ConcurrentHashMap<>();
    private static final Gson GSON = new GsonBuilder().create();

    private final File configFile;
    private final Map<String, Object> runtimeConfigCache = new ConcurrentHashMap<>();
    private JsonObject rootJsonConfig;
    private volatile boolean dirty = false;

    public AcademyCraftConfig(File configFile) {
        this.configFile = configFile;
        load();
    }

    public static void registerTypeHandler(String configKey, TypeHandler<?> handler) {
        HANDLER_MAP.put(configKey, handler);
    }

    public static void registerTypeHandler(ResourceLocation configKey, TypeHandler<?> handler) {
        registerTypeHandler(Util.makeDescriptionId("config", configKey), handler);
    }

    public boolean hasTypeHandler(ResourceLocation configKey) {
        return HANDLER_MAP.containsKey(Util.makeDescriptionId("config", configKey));
    }

    private void load() {
        if (configFile.exists() && configFile.length() > 0) {
            try (var reader = new FileReader(configFile)) {
                var parsedElement = JsonParser.parseReader(reader);
                rootJsonConfig = parsedElement.isJsonObject() ? parsedElement.getAsJsonObject() : new JsonObject();
            } catch (IOException | JsonSyntaxException e) {
                rootJsonConfig = new JsonObject();
            }
        } else {
            rootJsonConfig = new JsonObject();
        }
        dirty = configFile.getName().equals("academy-client.json") && ClientConfigMigration.migrate(rootJsonConfig);
    }

    public void save() {
        var newRootJson = rootJsonConfig.deepCopy();
        for (var cacheEntry : runtimeConfigCache.entrySet()) {
            var configKey = cacheEntry.getKey();
            var configInstance = cacheEntry.getValue();
            var handler = HANDLER_MAP.get(configKey);
            if (handler != null) {
                newRootJson.add(configKey, serializeWithHandler(handler, UncheckedUtil.uncheckedCast(configInstance)));
            }
        }
        if (!dirty && newRootJson.equals(rootJsonConfig)) {
            return;
        }
        rootJsonConfig = newRootJson;

        try (var writer = new FileWriter(configFile)) {
            var gsonPretty = new GsonBuilder().setPrettyPrinting().create();
            gsonPretty.toJson(rootJsonConfig, writer);
            dirty = false;
        } catch (Throwable e) {
            LOGGER.warn("Failed to save config to {}", configFile.getAbsolutePath(), e);
        }
    }

    private <T> JsonElement serializeWithHandler(TypeHandler<T> handler, T instance) {
        return handler.getAdapter(GSON).toJsonTree(instance);
    }

    public <T> T getConfig(ResourceLocation configKey) {
        return getConfig(Util.makeDescriptionId("config", configKey));
    }

    public <T> T getConfig(String configKey) {
        var cachedInstance = runtimeConfigCache.get(configKey);
        if (cachedInstance != null) {
            return UncheckedUtil.uncheckedCast(cachedInstance);
        }

        TypeHandler<T> handler = UncheckedUtil.uncheckedCast(HANDLER_MAP.get(configKey));

        if (handler == null) {
            throw new IllegalStateException("No TypeHandler registered for key: " + configKey);
        }

        var jsonElement = rootJsonConfig.get(configKey);
        T configInstance;

        if (jsonElement == null || jsonElement.isJsonNull()) {
            configInstance = handler.getDefault();
            dirty = true;
        } else {
            configInstance = handler.getAdapter(GSON).fromJsonTree(jsonElement);
        }

        runtimeConfigCache.put(configKey, configInstance);
        return configInstance;
    }

    public void setConfig(ResourceLocation configKey, Object configInstance) {
        setConfig(Util.makeDescriptionId("config", configKey), configInstance);
    }

    public void setConfig(String configKey, Object configInstance) {
        var handler = HANDLER_MAP.get(configKey);
        if (handler == null) {
            LOGGER.warn("Attempted to set config for unregistered key: {}", configKey);
            return;
        }
        if (!handler.getTypeClass().isInstance(configInstance)) {
            LOGGER.warn("Attempted to set config with incorrect type for key: {}. Expected {}, got {}",
                    configKey, handler.getTypeClass().getName(), configInstance.getClass().getName());
            return;
        }

        runtimeConfigCache.put(configKey, configInstance);
        dirty = true;
    }
}
