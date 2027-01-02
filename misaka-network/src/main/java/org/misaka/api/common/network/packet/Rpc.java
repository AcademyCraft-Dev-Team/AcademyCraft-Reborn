package org.misaka.api.common.network.packet;

import com.google.common.reflect.TypeToken;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.function.Supplier;

public abstract sealed class Rpc<Q, R> extends PacketType<Q> permits ServerboundRpc, ClientboundRpc {
    private final PacketType<R> response;

    Rpc(Direction direction, Class<Q> request, Supplier<StreamCodec<ByteBuf, Q>> requestCodec,
        Class<R> response, Supplier<StreamCodec<ByteBuf, R>> responseCodec) {
        super(request, requestCodec, direction, Purpose.REQUEST);
        var contract = direction == Direction.SERVERBOUND ? ServerboundRequest.class : ClientboundRequest.class;
        var declared = TypeToken.of(request).resolveType(contract.getTypeParameters()[0]).getType();
        if (declared != response) {
            throw new IllegalArgumentException("RPC " + request.getName() + " declares response "
                    + declared.getTypeName() + ", got " + response.getName());
        }
        var reverse = direction == Direction.SERVERBOUND ? Direction.CLIENTBOUND : Direction.SERVERBOUND;
        this.response = new PacketType<>(response, responseCodec, reverse, Purpose.RESPONSE);
    }

    public final PacketType<R> response() {
        return response;
    }
}
