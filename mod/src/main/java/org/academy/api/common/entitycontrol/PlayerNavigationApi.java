package org.academy.api.common.entitycontrol;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

public final class PlayerNavigationApi {
    private PlayerNavigationApi() {
    }

    public static void registerAdapter(ResourceLocation id, int priority, PlayerNavigationAdapter adapter) {
        PlayerNavigationRuntime.registerAdapter(id, priority, adapter);
    }

    public static Optional<PlayerNavigationAdapter> findAdapter(
            ServerPlayer subject,
            PlayerMovementMode mode
    ) {
        return PlayerNavigationRuntime.findAdapter(subject, mode);
    }
}
