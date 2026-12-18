package org.academy.internal.server.misaka;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

public final class MisakaPlayers {
    private MisakaPlayers() {
    }

    public static @Nullable ServerPlayer findOnlineByName(@Nullable MinecraftServer server, @Nullable String name) {
        if (server == null || name == null || name.isBlank()) {
            return null;
        }
        return server.getPlayerList().getPlayerByName(name.trim());
    }
}
