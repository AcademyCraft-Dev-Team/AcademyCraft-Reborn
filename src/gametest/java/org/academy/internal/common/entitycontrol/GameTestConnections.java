package org.academy.internal.common.entitycontrol;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

public final class GameTestConnections {
    private GameTestConnections() {
    }

    public static EmbeddedChannel connect(Connection connection) {
        var channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        return channel;
    }
}
