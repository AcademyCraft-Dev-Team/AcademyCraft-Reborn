package org.misaka.api.client.network;

import net.minecraft.client.multiplayer.ClientPacketListener;

import java.util.Objects;

public record ClientReceiveContext(ClientPacketListener listener) {
    public ClientReceiveContext {
        Objects.requireNonNull(listener);
    }
}
