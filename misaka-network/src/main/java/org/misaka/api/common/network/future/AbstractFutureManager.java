package org.misaka.api.common.network.future;

import com.mojang.logging.LogUtils;
import net.minecraft.network.PacketListener;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetwork;
import org.misaka.api.common.network.NetworkSystem;
import org.misaka.api.common.network.future.packet.FutureRequestPacket;
import org.misaka.api.common.network.future.packet.FutureResponsePacket;
import org.misaka.api.common.network.packet.PacketType;
import org.misaka.api.common.network.packet.Rpc;
import org.slf4j.Logger;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;

public abstract class AbstractFutureManager<C> {
    private static final Logger LOGGER = LogUtils.getLogger();
    protected static final long DEFAULT_TIMEOUT_MS = 60_000;
    private final Map<Integer, Pending<?>> pending = new ConcurrentHashMap<>();
    private final Map<PacketType<?>, BiFunction<FutureRequestPacket, C, FutureResponsePacket>> handlers = new ConcurrentHashMap<>();
    private final AtomicInteger nextId = new AtomicInteger();
    private @Nullable ScheduledFuture<?> cleanup;

    private record Pending<R>(PacketType<R> response, Consumer<@Nullable R> callback, PacketListener listener,
                              Executor executor, long deadline, AtomicBoolean timeoutQueued) {
        void deliver(@Nullable R value) {
            try {
                callback.accept(value);
            } catch (Exception e) {
                LOGGER.error("Error executing future callback", e);
            }
        }
    }

    private synchronized void updateCleanup() {
        if (pending.isEmpty()) {
            if (cleanup != null) cleanup.cancel(false);
            cleanup = null;
        } else if (cleanup == null) {
            cleanup = MisakaNetwork.EXECUTOR_SERVICE.scheduleWithFixedDelay(
                    () -> expire(System.nanoTime()), 1, 1, TimeUnit.SECONDS);
        }
    }

    public final void clear() {
        cancelPending();
        handlers.clear();
    }

    public final void cancelPending() {
        pending.clear();
        updateCleanup();
    }

    public final void disconnect(PacketListener listener) {
        pending.values().removeIf(info -> info.listener() == listener);
        updateCleanup();
    }

    protected final <Q, R> void bind(Rpc<Q, R> rpc, BiFunction<Q, C, R> handler) {
        Objects.requireNonNull(rpc, "rpc");
        Objects.requireNonNull(handler, "handler");
        var existing = handlers.putIfAbsent(rpc, (message, context) -> {
            var reply = handler.apply(rpc.decode(message.bytes()), context);
            var type = rpc.response();
            if (reply == null || reply.getClass() != type.packetClass()) {
                throw new IllegalArgumentException("RPC " + rpc.packetClass().getName() + " expected response "
                        + type.packetClass().getName() + ", got " + (reply == null ? "null" : reply.getClass().getName()));
            }
            return new FutureResponsePacket(message.futureId(), type.getPacketId(), type.encode(reply));
        });
        if (existing != null) throw new IllegalStateException("Duplicate RPC handler for " + rpc.packetClass().getName());
    }

    protected final <Q, R> void sendRequest(Rpc<Q, R> rpc, Object request, Consumer<@Nullable R> callback,
                                            long timeoutMillis, PacketListener listener, Executor executor,
                                            Consumer<FutureRequestPacket> sender) {
        if (request.getClass() != rpc.packetClass()) {
            throw new IllegalArgumentException("Expected RPC request " + rpc.packetClass().getName()
                    + ", got " + request.getClass().getName());
        }
        int requestId = rpc.getPacketId();
        rpc.response().getPacketId();
        var bytes = rpc.encode(rpc.packetClass().cast(request));
        var info = new Pending<>(rpc.response(), Objects.requireNonNull(callback), listener, executor,
                System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis), new AtomicBoolean());
        int id;
        do {
            id = nextId.getAndUpdate(value -> value == Integer.MAX_VALUE ? 0 : value + 1);
        } while (pending.putIfAbsent(id, info) != null);
        try {
            updateCleanup();
            sender.accept(new FutureRequestPacket(id, requestId, bytes));
        } catch (RuntimeException | Error e) {
            remove(id, info);
            throw e;
        }
    }

    protected final void handleRequest(FutureRequestPacket message, C context, Consumer<FutureResponsePacket> sender) {
        var type = NetworkSystem.getPacketTypeById(message.targetPacketTypeId());
        var handler = handlers.get(type);
        if (handler == null) {
            LOGGER.warn("No RPC handler for request ID {}", message.targetPacketTypeId());
            return;
        }
        sender.accept(handler.apply(message, context));
    }

    protected final void handleResponse(FutureResponsePacket message, PacketListener listener) {
        var info = pending.get(message.futureId());
        if (info == null || info.listener() != listener || !listener.isAcceptingMessages()) return;
        if (NetworkSystem.getPacketTypeById(message.targetPacketTypeId()) != info.response()) return;
        complete(message, info);
    }

    private <R> void complete(FutureResponsePacket message, Pending<R> info) {
        var value = info.response().decode(message.bytes());
        if (remove(message.futureId(), info)) info.deliver(value);
    }

    private boolean remove(int id, Pending<?> info) {
        if (!pending.remove(id, info)) return false;
        if (pending.isEmpty()) updateCleanup();
        return true;
    }

    final void expire(long now) {
        pending.forEach((id, info) -> {
            if (now - info.deadline() < 0 || !info.timeoutQueued().compareAndSet(false, true)) return;
            try {
                info.executor().execute(() -> {
                    if (remove(id, info) && info.listener().isAcceptingMessages()) info.deliver(null);
                });
            } catch (RejectedExecutionException ignored) {
                remove(id, info);
            }
        });
    }
}
