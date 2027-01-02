package org.misaka.api.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.function.Supplier;

public final class ClientboundRpc<Q extends ClientboundRequest<R>, R> extends Rpc<Q, R> {
    ClientboundRpc(Class<Q> request, Supplier<StreamCodec<ByteBuf, Q>> requestCodec,
                   Class<R> response, Supplier<StreamCodec<ByteBuf, R>> responseCodec) {
        super(Direction.CLIENTBOUND, request, requestCodec, response, responseCodec);
    }
}
