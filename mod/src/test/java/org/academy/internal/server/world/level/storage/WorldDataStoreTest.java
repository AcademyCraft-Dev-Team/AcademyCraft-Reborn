package org.academy.internal.server.world.level.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;

class WorldDataStoreTest {
    @TempDir
    Path directory;

    @Test
    void savesDirtyAbilityDataAndKeepsTheExistingFileOnWriteFailure() throws IOException {
        var target = directory.resolve("academy.json");
        var worldData = new WorldData();
        var playerId = UUID.randomUUID();
        var player = new PlayerData();
        worldData.getPlayers().put(playerId, player);
        player.markDirty();

        var store = new WorldDataStore(worldData, target, Runnable::run);
        assertTrue(store.startSave());
        store.finishSave();
        assertFalse(player.isDirty());
        var firstSnapshot = Files.readString(target, StandardCharsets.UTF_8);
        assertTrue(firstSnapshot.contains(playerId.toString()));

        player.dismissProgramStarter();
        assertTrue(player.isDirty());
        var unavailableTarget = directory.resolve("unavailable.json");
        Files.createDirectory(unavailableTarget);
        Files.writeString(unavailableTarget.resolve("keep"), "original");
        var unavailableStore = new WorldDataStore(worldData, unavailableTarget, Runnable::run);
        assertTrue(unavailableStore.startSave());
        assertThrows(CompletionException.class, unavailableStore::finishCompletedSave);
        assertTrue(player.isDirty());
        assertEquals("original", Files.readString(unavailableTarget.resolve("keep")));
        assertEquals(firstSnapshot, Files.readString(target, StandardCharsets.UTF_8));

        assertTrue(store.startSave());
        store.finishSave();
        assertFalse(player.isDirty());
        assertTrue(WorldData.getWorldData(target.toFile()).getPlayers().get(playerId)
                .isProgramStarterDismissed());
    }

    @Test
    void writesDetachedDirtyRecordsAndRetainsChangesMadeDuringTheWrite() throws IOException {
        var target = directory.resolve("academy.json");
        var world = new WorldData();
        var activeId = UUID.randomUUID();
        var offlineId = UUID.randomUUID();
        var active = new PlayerData();
        var offline = new PlayerData();
        offline.dismissProgramStarter();
        world.getPlayers().put(offlineId, offline);
        var tasks = new ArrayDeque<Runnable>();
        var store = new WorldDataStore(world, target, tasks::addLast);

        assertTrue(store.startSave());
        tasks.removeFirst().run();
        store.finishCompletedSave();

        world.getPlayers().put(activeId, active);
        active.setAbilityProgramBook("academy:test", "before");
        assertTrue(store.startSave());
        active.setAbilityProgramBook("academy:test", "after");
        store.finishCompletedSave();
        assertTrue(store.isSaving());
        assertFalse(store.startSave());
        tasks.removeFirst().run();
        store.finishCompletedSave();

        var first = WorldData.createGson().fromJson(Files.readString(target), WorldData.class);
        assertEquals("before", first.getPlayers().get(activeId).getAbilityProgramBooks().get("academy:test"));
        assertTrue(first.getPlayers().get(offlineId).isProgramStarterDismissed());
        assertTrue(active.isDirty());

        assertTrue(store.startSave());
        tasks.removeFirst().run();
        store.finishSave();
        var second = WorldData.createGson().fromJson(Files.readString(target), WorldData.class);
        assertEquals("after", second.getPlayers().get(activeId).getAbilityProgramBooks().get("academy:test"));
        assertTrue(second.getPlayers().get(offlineId).isProgramStarterDismissed());
        assertFalse(store.startSave());
    }

    @Test
    void refusesToReplaceAnInvalidExistingSave() throws IOException {
        var target = directory.resolve("academy.json");
        Files.writeString(target, "{broken json", StandardCharsets.UTF_8);

        assertThrows(IllegalStateException.class, () -> WorldData.getWorldData(target.toFile()));
        assertEquals("{broken json", Files.readString(target, StandardCharsets.UTF_8));
    }

    @Test
    void startsEmptyWhenTheSaveDoesNotExist() {
        var target = directory.resolve("academy.json");
        assertTrue(WorldData.getWorldData(target.toFile()).getPlayers().isEmpty());
        assertFalse(Files.exists(target));
    }
}
