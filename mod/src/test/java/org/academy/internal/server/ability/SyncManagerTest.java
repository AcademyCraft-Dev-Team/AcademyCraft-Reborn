package org.academy.internal.server.ability;

import org.academy.api.common.ability.SyncTypes;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SyncManagerTest {
    private static SyncManager offlineManager() {
        var context = (MinecraftServerContext) Proxy.newProxyInstance(
                MinecraftServerContext.class.getClassLoader(),
                new Class<?>[]{MinecraftServerContext.class},
                (ignoredProxy, method, ignoredArguments) -> {
                    throw new AssertionError("Unexpected server access: " + method.getName());
                }
        );
        return new SyncManager(context);
    }

    @Test
    void reentrantSyncsAndTasksRemainQueuedForNextTick() {
        var queue = new SyncManager.PendingSync();
        queue.add(SyncTypes.SKILL_DATA);
        queue.add(SyncTypes.SKILL_DATA);
        var current = queue.drain();
        queue.add(SyncTypes.SKILL_DATA);
        assertEquals(1, current.size());
        assertEquals(current, queue.drain());
        assertTrue(queue.drain().isEmpty());

        var manager = offlineManager();
        var calls = new ArrayList<Integer>();
        manager.addTask(() -> {
            calls.add(1);
            manager.addTask(() -> calls.add(3));
        });
        manager.addTask(() -> calls.add(2));
        manager.processPendingTasks();
        assertEquals(List.of(1, 2), calls);
        manager.processPendingTasks();
        assertEquals(List.of(1, 2, 3), calls);
    }

    @Test
    void closingDuringDispatchDiscardsTheRestOfTheDrainedBatch() {
        var manager = offlineManager();
        manager.addTask(manager::close);
        manager.addTask(() -> {
            throw new AssertionError("stale callback");
        });
        manager.processPendingTasks();
        manager.processPendingTasks();
    }

    @Test
    void ignoresLateSyncRequestsAfterPlayerLogout() {
        var manager = offlineManager();
        var playerId = UUID.randomUUID();

        assertFalse(manager.schedulePlayerSync(playerId, SyncTypes.SKILL_DATA));

        manager.registerPlayer(playerId);
        assertTrue(manager.schedulePlayerSync(playerId, SyncTypes.SKILL_DATA));

        manager.unregisterPlayer(playerId);
        assertFalse(manager.schedulePlayerSync(playerId, SyncTypes.SKILL_DATA));
    }

    @Test
    void closedManagerIgnoresLateLoginAndTasksAndDetachesServer() {
        var manager = offlineManager();
        var id = UUID.randomUUID();
        manager.registerPlayer(id);
        manager.addTask(() -> {
            throw new AssertionError("pending");
        });
        manager.close();
        manager.close();
        manager.registerPlayer(id);
        manager.addTask(() -> {
            throw new AssertionError("late");
        });
        manager.processPendingTasks();
        assertFalse(manager.schedulePlayerSync(id, SyncTypes.SKILL_DATA));
        Assertions.assertNull(manager.getOnlinePlayer(id));
    }

    @Test
    void rejectsInvalidSyncRequestsWithoutCreatingQueues() {
        var manager = offlineManager();
        var playerId = UUID.randomUUID();

        manager.registerPlayer(playerId);
        assertFalse(manager.schedulePlayerSync(null, SyncTypes.SKILL_DATA));
        assertFalse(manager.schedulePlayerSync(playerId, null));
    }
}
