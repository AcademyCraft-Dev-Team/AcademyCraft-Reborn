package org.academy.internal.server.world.level.storage;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

/** Captures dirty player records on the server thread and writes them on a single in-flight worker. */
public final class WorldDataStore {
    private static final Gson GSON = WorldData.createGson();
    private final WorldData worldData;
    private final Path target;
    private final Executor executor;
    private @Nullable PendingSave pending;

    public WorldDataStore(WorldData worldData, Path target) {
        this(worldData, target, task -> Thread.ofPlatform().daemon().name("Academy player data save").start(task));
    }

    WorldDataStore(WorldData worldData, Path target, Executor executor) {
        this.worldData = worldData;
        this.target = target;
        this.executor = executor;
    }

    public boolean isSaving() {
        return pending != null;
    }

    public boolean startSave() {
        if (pending != null) return false;
        var updates = new HashMap<String, JsonElement>();
        var dirtyPlayers = new HashMap<UUID, Player>();
        worldData.getPlayers().forEach((id, player) -> {
            if (player.isDirty()) {
                updates.put(id.toString(), GSON.toJsonTree(player));
                dirtyPlayers.put(id, player);
            }
        });
        if (updates.isEmpty()) return false;

        var write = CompletableFuture.runAsync(() -> {
            try {
                writeUpdates(target, updates);
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }, executor);
        // New edits during the write operation can mark the live records dirty again.
        dirtyPlayers.values().forEach(Player::clean);
        pending = new PendingSave(dirtyPlayers, write);
        return true;
    }

    public void finishCompletedSave() {
        if (pending != null && pending.write().isDone()) finishSave();
    }

    public void finishSave() {
        var current = pending;
        if (current == null) return;
        try {
            current.write().join();
        } catch (CompletionException error) {
            current.players().forEach((id, player) -> {
                if (worldData.getPlayers().get(id) == player) player.markDirty();
            });
            throw error;
        } finally {
            pending = null;
        }
    }

    private static void writeUpdates(Path target, Map<String, JsonElement> updates) throws IOException {
        JsonObject snapshot;
        if (Files.notExists(target)) {
            snapshot = new JsonObject();
            snapshot.add("players", new JsonObject());
        } else {
            try (var reader = Files.newBufferedReader(target, StandardCharsets.UTF_8)) {
                snapshot = JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
        var players = snapshot.getAsJsonObject("players");
        if (players == null) throw new IOException("Missing players in Academy world data: " + target);
        updates.forEach(players::add);
        writeAtomically(target, snapshot);
    }

    private static void writeAtomically(Path target, JsonObject snapshot) throws IOException {
        var absoluteTarget = target.toAbsolutePath();
        var temporary = Files.createTempFile(absoluteTarget.getParent(),
                absoluteTarget.getFileName().toString(), ".tmp");
        try {
            try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE);
                 var writer = new BufferedWriter(Channels.newWriter(channel, StandardCharsets.UTF_8))) {
                GSON.toJson(snapshot, writer);
                writer.flush();
                channel.force(true);
            }
            try {
                Files.move(temporary, absoluteTarget,
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, absoluteTarget, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private record PendingSave(Map<UUID, Player> players, CompletableFuture<Void> write) {}
}
