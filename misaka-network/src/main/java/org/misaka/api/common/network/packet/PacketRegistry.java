package org.misaka.api.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.misaka.api.common.registries.MisakaNetworkRegistries;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

public final class PacketRegistry {
    private final String namespace;
    private final Map<String, PacketType<?>> entries = new LinkedHashMap<>();
    private boolean registered;

    public PacketRegistry(String namespace) {
        this.namespace = namespace;
    }

    public synchronized void register(IEventBus bus) {
        if (registered) throw new IllegalStateException("Already registered " + namespace);
        var types = DeferredRegister.create(MisakaNetworkRegistries.Keys.PACKET_TYPES, namespace);
        entries.forEach((name, type) -> types.register(name, () -> type));
        types.register(bus);
        registered = true;
    }

    public <P extends Serverbound> PacketType<P> serverbound(String name, Class<P> type, Supplier<StreamCodec<ByteBuf, P>> codec) {
        return add(name, new PacketType<>(type, codec, PacketType.Direction.SERVERBOUND, PacketType.Purpose.MESSAGE));
    }

    public <P extends Clientbound> PacketType<P> clientbound(String name, Class<P> type, Supplier<StreamCodec<ByteBuf, P>> codec) {
        return add(name, new PacketType<>(type, codec, PacketType.Direction.CLIENTBOUND, PacketType.Purpose.MESSAGE));
    }

    public <Q extends ServerboundRequest<R>, R> ServerboundRpc<Q, R> serverboundRpc(
            String name, Class<Q> request, Supplier<StreamCodec<ByteBuf, Q>> requestCodec,
            String reply, Class<R> response, Supplier<StreamCodec<ByteBuf, R>> responseCodec) {
        return addRpc(name, reply, new ServerboundRpc<>(request, requestCodec, response, responseCodec));
    }

    public <Q extends ClientboundRequest<R>, R> ClientboundRpc<Q, R> clientboundRpc(
            String name, Class<Q> request, Supplier<StreamCodec<ByteBuf, Q>> requestCodec,
            String reply, Class<R> response, Supplier<StreamCodec<ByteBuf, R>> responseCodec) {
        return addRpc(name, reply, new ClientboundRpc<>(request, requestCodec, response, responseCodec));
    }

    private synchronized <T extends Rpc<?, ?>> T addRpc(String name, String reply, T rpc) {
        requireAvailable(name);
        requireAvailable(reply);
        if (name.equals(reply)) throw new IllegalArgumentException("RPC request and response share packet name " + name);
        entries.put(name, rpc);
        entries.put(reply, rpc.response());
        return rpc;
    }

    private synchronized <T extends PacketType<?>> T add(String name, T type) {
        requireAvailable(name);
        entries.put(name, type);
        return type;
    }

    private void requireAvailable(String name) {
        if (registered) throw new IllegalStateException("Already registered " + namespace);
        if (entries.containsKey(Objects.requireNonNull(name, "packet name"))) {
            throw new IllegalArgumentException("Duplicate packet name " + name);
        }
    }
}
