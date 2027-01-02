package org.misaka.api.client.network.future;

import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;
import org.misaka.api.client.network.ClientReceiveContext;
import org.misaka.api.common.network.NetworkSystem;
import org.misaka.api.common.network.future.AbstractFutureManager;
import org.misaka.api.common.network.future.packet.FuturePacket;
import org.misaka.api.common.network.future.packet.FutureRequestPacket;
import org.misaka.api.common.network.future.packet.FutureResponsePacket;
import org.misaka.api.common.network.packet.*;

import java.util.function.BiFunction;
import java.util.function.Consumer;

public final class FutureManagerClient extends AbstractFutureManager<ClientReceiveContext> {
    public <Q extends ClientboundRequest<R>, R> void register(ClientboundRpc<Q, R> rpc, BiFunction<Q, ClientReceiveContext, R> handler) {
        bind(rpc, handler);
    }

    public <R> void send(ServerboundRequest<R> request, Consumer<@Nullable R> callback, long timeoutMillis) {
        var client = Minecraft.getInstance();
        var listener = client.getConnection();
        if (listener == null || !listener.isAcceptingMessages()) {
            callback.accept(null);
            return;
        }
        sendRequest(NetworkSystem.serverboundRpc(request), request, callback, timeoutMillis, listener, client,
                message -> listener.send(C2SPacket.rpc(message)));
    }

    public <R> void send(ServerboundRequest<R> request, Consumer<@Nullable R> callback) {
        send(request, callback, DEFAULT_TIMEOUT_MS);
    }

    public void receive(FuturePacket message, ClientReceiveContext context) {
        switch (message) {
            case FutureRequestPacket request -> handleRequest(request, context,
                    reply -> context.listener().send(C2SPacket.rpc(reply)));
            case FutureResponsePacket response -> handleResponse(response, context.listener());
        }
    }
}
