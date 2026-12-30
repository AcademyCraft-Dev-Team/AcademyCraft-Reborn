package org.academy.internal.common.util;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

public final class ServerHost {
    private ServerHost() {
    }

    public static @Nullable MinecraftServer server(Level level) {
        return level.getServer();
    }

    public static boolean isOffServerThread(Level level) {
        var server = server(level);
        return server == null || !server.isSameThread();
    }
}
