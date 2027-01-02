package org.misaka.api.server.network.future;

import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.NetworkSystem;
import org.misaka.api.common.network.future.AbstractFutureManager;
import org.misaka.api.common.network.future.packet.FuturePacket;
import org.misaka.api.common.network.future.packet.FutureRequestPacket;
import org.misaka.api.common.network.future.packet.FutureResponsePacket;
import org.misaka.api.common.network.packet.*;
import org.misaka.api.server.network.ServerReceiveContext;

import java.util.function.BiFunction;
import java.util.function.Consumer;

public final class FutureManagerServer extends AbstractFutureManager<ServerReceiveContext> {
    public <Q extends ServerboundRequest<R>, R> void register(ServerboundRpc<Q, R> rpc, BiFunction<Q, ServerReceiveContext, R> handler) {
        bind(rpc, handler);
    }

    public <R> void sendRequestToClient(ServerPlayer player, ClientboundRequest<R> request, Consumer<@Nullable R> callback,
                                        long timeoutMillis) {
        var listener = player.connection;
        if (listener == null || !listener.isAcceptingMessages()) {
            callback.accept(null);
            return;
        }
        sendRequest(NetworkSystem.clientboundRpc(request), request, callback, timeoutMillis, listener, player.level().getServer(),
                message -> S2CPacket.sendRpc(listener, message));
    }

    public <R> void sendRequestToClient(ServerPlayer player, ClientboundRequest<R> request, Consumer<@Nullable R> callback) {
        sendRequestToClient(player, request, callback, DEFAULT_TIMEOUT_MS);
    }

    public void receive(FuturePacket message, ServerReceiveContext context) {
        switch (message) {
            case FutureRequestPacket request -> handleRequest(request, context,
                    reply -> S2CPacket.sendRpc(context.listener(), reply));
            case FutureResponsePacket response -> handleResponse(response, context.listener());
        }
    }
}
