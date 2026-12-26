package org.academy.internal.server.ability;

import org.academy.api.server.vanilla.MinecraftServerContext;

import java.lang.reflect.Proxy;

final class OfflineSyncFixture {
    private OfflineSyncFixture() {
    }

    static SyncManager create() {
        var context = (MinecraftServerContext) Proxy.newProxyInstance(
                MinecraftServerContext.class.getClassLoader(),
                new Class<?>[]{MinecraftServerContext.class},
                (_, method, _) -> {
                    throw new AssertionError("Unexpected server access: " + method.getName());
                }
        );
        return new SyncManager(context);
    }
}
