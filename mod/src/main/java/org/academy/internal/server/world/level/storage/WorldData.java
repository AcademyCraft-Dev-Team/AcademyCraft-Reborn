package org.academy.internal.server.world.level.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import com.google.gson.annotations.SerializedName;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.data.SkillData;
import org.academy.api.common.ability.data.SkillDataSerializer;
import org.academy.api.common.util.GsonUtil;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class WorldData implements org.academy.api.server.ability.AbilitySave {
    private static final Logger LOGGER = AcademyCraft.getLogger();

    @SerializedName("players")
    private final Map<UUID, PlayerData> players = new HashMap<>();

    public static Gson createGson() {
        return new GsonBuilder()
                .setPrettyPrinting()
                .registerTypeAdapterFactory(new LegacyPlayerStateAdapter())
                .registerTypeAdapter(SkillData.class, new SkillDataSerializer<>())
                .create();
    }

    private static boolean isValidFile(File file) {
        var gson = createGson();

        try (var fileReader = new FileReader(file)) {
            JsonObject jsonObject;

            try {
                jsonObject = gson.<@Nullable JsonObject>fromJson(fileReader, JsonObject.class);
            } catch (JsonSyntaxException e) {
                return false;
            }

            if (jsonObject == null) return false;

            var fields = WorldData.class.getDeclaredFields();

            return GsonUtil.isValidField(jsonObject, fields);
        } catch (IOException e) {
            return false;
        }
    }

    public static WorldData getWorldData(File file) {
        var gson = createGson();
        if (!isValidFile(file)) {
            var worldData = new WorldData();
            LOGGER.debug("Creating new world data file.");
            try (var fileWriter = new FileWriter(file)) {
                gson.toJson(worldData, fileWriter);
            } catch (IOException e) {
                throw new RuntimeException("Failed to create world data file", e);
            }
            return worldData;
        }

        try (var reader = new FileReader(file)) {
            var worldData = gson.fromJson(reader, WorldData.class);
            worldData.migrateLegacyData();
            return worldData;
        } catch (IOException e) {
            throw new RuntimeException("Failed to read world data file", e);
        }
    }

    boolean migrateLegacyData() {
        var changed = false;
        for (var player : players.values()) changed |= player.migrateLegacyData();
        return changed;
    }

    public void prepareForSave(Gson gson) {
        for (var player : players.values()) {
            player.prepareExtensionsForSave(gson);
        }
    }

    public Map<UUID, PlayerData> getPlayers() {
        return players;
    }
}
