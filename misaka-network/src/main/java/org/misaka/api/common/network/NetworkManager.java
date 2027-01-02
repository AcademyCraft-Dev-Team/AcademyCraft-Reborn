package org.misaka.api.common.network;

import com.mojang.logging.LogUtils;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.listener.PacketHandler;
import org.misaka.internal.ListenerFactory;
import org.slf4j.Logger;

import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

public final class NetworkManager<M, C> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private volatile IdentityHashMap<Class<?>, PacketHandler[]> typedHandlers = new IdentityHashMap<>(4);
    private final Map<Object, Map<Class<?>, PacketHandler[]>> handlersByTarget = new IdentityHashMap<>();

    private final Class<M> direction;
    private final Class<C> context;

    public NetworkManager(Class<M> direction, Class<C> context) {
        this.direction = direction;
        this.context = context;
    }

    @SuppressWarnings("unchecked")
    private IdentityHashMap<Class<?>, PacketHandler[]> copyHandlers() {
        return (IdentityHashMap<Class<?>, PacketHandler[]>) typedHandlers.clone();
    }

    private static PacketHandler[] append(PacketHandler[] previous, PacketHandler[] group) {
        var updated = Arrays.copyOf(previous, previous.length + group.length);
        System.arraycopy(group, 0, updated, previous.length, group.length);
        return updated;
    }

    public void register(Class<?> listenerClass) {
        registerTarget(listenerClass, null);
    }

    public void register(Object listenerInstance) {
        registerTarget(listenerInstance.getClass(), listenerInstance);
    }

    private synchronized void registerTarget(Class<?> listenerClass, @Nullable Object instance) {
        var target = instance == null ? listenerClass : instance;
        if (handlersByTarget.containsKey(target)) return;
        var bindings = ListenerFactory.packetHandlers(listenerClass, instance, direction, context);
        if (bindings.isEmpty()) return;
        Map<Class<?>, PacketHandler[]> groups;
        if (bindings.size() == 1) {
            var binding = bindings.getFirst();
            groups = Map.of(binding.type(), new PacketHandler[]{binding.handler()});
        } else {
            groups = HashMap.newHashMap(bindings.size());
            for (var binding : bindings) {
                groups.merge(binding.type(), new PacketHandler[]{binding.handler()}, NetworkManager::append);
            }
        }
        var updated = copyHandlers();
        groups.forEach((type, group) -> updated.merge(type, group, NetworkManager::append));
        handlersByTarget.put(target, groups);
        typedHandlers = updated;
    }

    public void unregister(Class<?> targetClass) {
        unregisterInternal(targetClass);
    }

    public void unregister(Object targetInstance) {
        unregisterInternal(targetInstance);
    }

    private synchronized void unregisterInternal(Object target) {
        var removed = handlersByTarget.remove(target);
        if (removed == null) return;
        var snapshot = copyHandlers();
        removed.forEach((type, group) -> {
            var handlers = snapshot.get(type);
            if (handlers.length == group.length) {
                snapshot.remove(type);
                return;
            }
            int start = 0;
            while (handlers[start] != group[0]) start++;
            var updated = Arrays.copyOf(handlers, handlers.length - group.length);
            System.arraycopy(handlers, start + group.length, updated, start, updated.length - start);
            snapshot.put(type, updated);
        });
        typedHandlers = snapshot;
    }

    public void dispatchPacket(M packet, C received) {
        var handlers = typedHandlers.get(packet.getClass());
        if (handlers == null) return;
        if (handlers.length == 1) {
            invoke(handlers[0], packet, received);
        } else {
            for (var handler : handlers) invoke(handler, packet, received);
        }
    }

    private static void invoke(PacketHandler handler, Object packet, Object received) {
        try {
            handler.handlePacket(packet, received);
        } catch (Throwable e) {
            LOGGER.error("Exception dispatching packet {} to handler {}: {}",
                    packet.getClass().getSimpleName(), handler.getClass().getName(), e.getMessage(), e);
        }
    }
}
