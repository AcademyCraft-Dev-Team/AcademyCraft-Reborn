package org.misaka.api.common.network.packet;

import com.google.common.base.Suppliers;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import org.misaka.api.common.network.future.packet.FuturePacket;
import org.misaka.api.common.registries.MisakaNetworkRegistries;

import java.util.Objects;
import java.util.function.Supplier;

public sealed class PacketType<P> permits Rpc {
    public enum Purpose { MESSAGE, REQUEST, RESPONSE, ENVELOPE }
    public enum Direction { CLIENTBOUND, SERVERBOUND, BOTH }

    private final Class<P> packetClass;
    private final Supplier<StreamCodec<ByteBuf, P>> codec;
    private final Direction direction;
    private final Purpose purpose;

    PacketType(Class<P> packetClass, Supplier<StreamCodec<ByteBuf, P>> codec, Direction direction, Purpose purpose) {
        this.packetClass = Objects.requireNonNull(packetClass);
        this.codec = Suppliers.memoize(() -> Objects.requireNonNull(codec.get(), packetClass.getName()));
        this.direction = direction;
        this.purpose = purpose;
        validate();
    }

    public static <E extends FuturePacket> PacketType<E> envelope(Class<E> type, Supplier<StreamCodec<ByteBuf, E>> codec) {
        return new PacketType<>(type, codec, Direction.BOTH, Purpose.ENVELOPE);
    }

    private void validate() {
        if (Serverbound.class.isAssignableFrom(packetClass) != (purpose == Purpose.MESSAGE && direction == Direction.SERVERBOUND)
                || Clientbound.class.isAssignableFrom(packetClass) != (purpose == Purpose.MESSAGE && direction == Direction.CLIENTBOUND)
                || ServerboundRequest.class.isAssignableFrom(packetClass) != (purpose == Purpose.REQUEST && direction == Direction.SERVERBOUND)
                || ClientboundRequest.class.isAssignableFrom(packetClass) != (purpose == Purpose.REQUEST && direction == Direction.CLIENTBOUND)
                || FuturePacket.class.isAssignableFrom(packetClass) != (purpose == Purpose.ENVELOPE)
                || (direction == Direction.BOTH) != (purpose == Purpose.ENVELOPE)) {
            throw new IllegalArgumentException("Conflicting direction or purpose for " + packetClass.getName());
        }
    }

    public final Class<P> packetClass() {
        return packetClass;
    }

    public final StreamCodec<ByteBuf, P> codec() {
        return codec.get();
    }

    public final Purpose purpose() {
        return purpose;
    }

    public final Direction direction() {
        return direction;
    }

    public final boolean accepts(PacketFlow flow) {
        return direction == Direction.BOTH || (flow == PacketFlow.CLIENTBOUND
                ? direction == Direction.CLIENTBOUND : direction == Direction.SERVERBOUND);
    }

    public final boolean acceptsOuter(PacketFlow flow) {
        return purpose == Purpose.ENVELOPE || purpose == Purpose.MESSAGE && accepts(flow);
    }

    public final int getPacketId() {
        int id = MisakaNetworkRegistries.PACKET_TYPES.getId(this);
        if (id < 0) throw new IllegalStateException("Unregistered packet " + packetClass.getName());
        return id;
    }

    public final byte[] encode(P value) {
        return PacketBytes.encode(codec(), packetClass.cast(value));
    }

    public final P decode(byte[] bytes) {
        var value = PacketBytes.decode(codec(), bytes);
        if (value.getClass() != packetClass) throw new IllegalArgumentException("Unexpected class for " + packetClass.getName());
        return value;
    }
}
