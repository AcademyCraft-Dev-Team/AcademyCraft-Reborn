package org.academy.internal.server.ability;

import org.academy.api.common.ability.SyncTypes;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void rejectsInvalidSyncRequestsWithoutCreatingQueues() {
        var manager = offlineManager();
        var playerId = UUID.randomUUID();

        manager.registerPlayer(playerId);
        assertFalse(manager.schedulePlayerSync(null, SyncTypes.SKILL_DATA));
        assertFalse(manager.schedulePlayerSync(playerId, null));
    }
}
