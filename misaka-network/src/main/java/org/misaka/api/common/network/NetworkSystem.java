package org.misaka.api.common.network;

import org.misaka.api.common.network.packet.*;

import java.util.HashMap;
import java.util.Map;

import static org.misaka.api.common.registries.MisakaNetworkRegistries.PACKET_TYPES;

public final class NetworkSystem {
    private static volatile boolean debugInfo;
    private static volatile Map<Class<?>, PacketType<?>> byClass = Map.of();

    private NetworkSystem() {}

    public static boolean isDebugInfo() {
        return debugInfo;
    }

    public static void setDebugInfo(boolean enabled) {
        debugInfo = enabled;
    }

    public static void progressRegistry() {
        byClass = index(PACKET_TYPES);
    }

    static Map<Class<?>, PacketType<?>> index(Iterable<PacketType<?>> types) {
        var index = new HashMap<Class<?>, PacketType<?>>();
        for (var type : types) {
            if (index.putIfAbsent(type.packetClass(), type) != null) {
                throw new IllegalStateException("Duplicate packet class " + type.packetClass().getName());
            }
        }
        for (var type : index.values()) {
            if (type instanceof Rpc<?, ?> rpc && index.get(rpc.response().packetClass()) != rpc.response()) {
                throw new IllegalStateException("Missing response for " + type.packetClass().getName());
            }
        }
        return Map.copyOf(index);
    }

    public static PacketType<?> getPacketTypeById(int id) {
        return PACKET_TYPES.byIdOrThrow(id);
    }

    @SuppressWarnings("unchecked")
    public static <P> PacketType<P> getPacketType(Class<P> packetClass) {
        var type = byClass.get(packetClass);
        if (type == null || type.packetClass() != packetClass) {
            throw new IllegalStateException("Unregistered packet class " + packetClass.getName());
        }
        return (PacketType<P>) type;
    }

    @SuppressWarnings("unchecked")
    public static <R> ServerboundRpc<?, R> serverboundRpc(ServerboundRequest<R> request) {
        if (getPacketType(request.getClass()) instanceof ServerboundRpc<?, ?> rpc) return (ServerboundRpc<?, R>) rpc;
        throw new IllegalArgumentException("Expected serverbound RPC");
    }

    @SuppressWarnings("unchecked")
    public static <R> ClientboundRpc<?, R> clientboundRpc(ClientboundRequest<R> request) {
        if (getPacketType(request.getClass()) instanceof ClientboundRpc<?, ?> rpc) return (ClientboundRpc<?, R>) rpc;
        throw new IllegalArgumentException("Expected clientbound RPC");
    }
}
