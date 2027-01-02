package org.misaka.api.server.network;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import java.util.Objects;

public record ServerReceiveContext(ServerGamePacketListenerImpl listener) {
    public ServerReceiveContext {
        Objects.requireNonNull(listener);
    }

    public ServerPlayer player() {
        return listener.getPlayer();
    }
}
