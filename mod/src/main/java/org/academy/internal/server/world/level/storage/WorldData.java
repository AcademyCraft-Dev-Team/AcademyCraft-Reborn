package org.academy.internal.server.world.level.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import com.google.gson.annotations.SerializedName;
import org.academy.api.common.ability.data.SkillData;
import org.academy.api.common.ability.data.SkillDataSerializer;
import org.academy.api.server.ability.AbilitySave;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class WorldData implements AbilitySave {
    @SerializedName("players")
    private final Map<UUID, PlayerData> players = new HashMap<>();

    public static Gson createGson() {
        return new GsonBuilder()
                .setPrettyPrinting()
                .registerTypeAdapterFactory(new LegacyPlayerStateAdapter())
                .registerTypeAdapter(SkillData.class, new SkillDataSerializer<>())
                .create();
    }

    public static WorldData getWorldData(File file) {
        if (Files.notExists(file.toPath())) return new WorldData();
        var gson = createGson();
        try (var reader = Files.newBufferedReader(file.toPath())) {
            var root = gson.fromJson(reader, JsonObject.class);
            if (root == null || !(root.get("players") instanceof JsonObject)) {
                throw new IllegalStateException("Invalid Academy world data: " + file);
            }
            var worldData = gson.fromJson(root, WorldData.class);
            if (worldData.players.values().stream().anyMatch(Objects::isNull)) {
                throw new IllegalStateException("Invalid Academy player record: " + file);
            }
            worldData.migrateLegacyData();
            return worldData;
        } catch (IOException | JsonSyntaxException e) {
            throw new IllegalStateException("Failed to read Academy world data: " + file, e);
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
