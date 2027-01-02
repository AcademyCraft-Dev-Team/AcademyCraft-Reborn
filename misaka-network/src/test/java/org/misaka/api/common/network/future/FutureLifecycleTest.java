package org.misaka.api.common.network.future;

import net.minecraft.core.Registry;
import net.minecraft.network.PacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.misaka.api.common.network.NetworkSystem;
import org.misaka.api.common.network.future.packet.FutureRequestPacket;
import org.misaka.api.common.network.future.packet.FutureResponsePacket;
import org.misaka.api.common.network.packet.*;

import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.*;
import static org.misaka.api.common.registries.MisakaNetworkRegistries.PACKET_TYPES;

class FutureLifecycleTest extends AbstractFutureManager<PacketListener> {
    record Query(int value) implements ServerboundRequest<Answer> {}
    record Answer(int value) {}
    record Check(boolean value) implements ClientboundRequest<Result> {}
    record Result(boolean value) {}

    private static final PacketRegistry TYPES = new PacketRegistry("test");
    private static final ServerboundRpc<Query, Answer> QUERY = TYPES.serverboundRpc(
            "query", Query.class, () -> ByteBufCodecs.INT.map(Query::new, Query::value),
            "answer", Answer.class, () -> ByteBufCodecs.INT.map(Answer::new, Answer::value));
    private static final ClientboundRpc<Check, Result> CHECK = TYPES.clientboundRpc(
            "check", Check.class, () -> ByteBufCodecs.BOOL.map(Check::new, Check::value),
            "result", Result.class, () -> ByteBufCodecs.BOOL.map(Result::new, Result::value));
    private final ArrayDeque<Runnable> main = new ArrayDeque<>();
    private final List<Answer> replies = new ArrayList<>();
    private final PacketListener peer = listener();

    @BeforeAll
    static void registerTypes() {
        for (var type : List.<PacketType<?>>of(QUERY, QUERY.response(), CHECK, CHECK.response())) {
            Registry.register(PACKET_TYPES, ResourceLocation.fromNamespaceAndPath("test", type.packetClass().getSimpleName().toLowerCase()), type);
        }
        NetworkSystem.progressRegistry();
    }

    @AfterEach
    void close() {
        clear();
    }

    private static PacketListener listener() {
        return (PacketListener) Proxy.newProxyInstance(PacketListener.class.getClassLoader(),
                new Class<?>[]{PacketListener.class}, (proxy, method, args) -> method.getName().equals("isAcceptingMessages"));
    }

    private FutureRequestPacket request(PacketListener source) {
        var sent = new ArrayDeque<FutureRequestPacket>();
        var query = new Query(42);
        sendRequest(NetworkSystem.serverboundRpc(query), query, replies::add, 100_000, source, main::add, sent::add);
        return sent.remove();
    }

    private FutureResponsePacket answer(int id) {
        return new FutureResponsePacket(id, QUERY.response().getPacketId(), QUERY.response().encode(new Answer(43)));
    }

    private void queueTimeouts() {
        expire(System.nanoTime() + 200_000_000_000L);
    }

    @Test
    void timeoutIsDeliveredOnceOnTheOwningExecutor() {
        var request = request(peer);
        expire(System.nanoTime());
        assertTrue(main.isEmpty());
        queueTimeouts();
        queueTimeouts();
        assertEquals(1, main.size());
        assertTrue(replies.isEmpty());
        main.remove().run();
        handleResponse(answer(request.futureId()), peer);
        assertEquals(1, replies.size());
        assertNull(replies.getFirst());
    }

    @Test
    void logoutInvalidatesQueuedCallbacksWithoutTouchingOtherPeers() {
        request(peer);
        request(listener());
        queueTimeouts();
        disconnect(peer);
        main.forEach(Runnable::run);
        assertEquals(1, replies.size());
        assertNull(replies.getFirst());
    }

    @Test
    void mismatchOrMalformedResponseCannotConsumePendingAndCorrectReplyWinsQueuedTimeout() {
        var id = request(peer).futureId();
        queueTimeouts();
        handleResponse(answer(id), listener());
        handleResponse(new FutureResponsePacket(id, CHECK.response().getPacketId(), new byte[0]), peer);
        handleResponse(new FutureResponsePacket(id, QUERY.getPacketId(), new byte[0]), peer);
        assertThrows(IndexOutOfBoundsException.class, () -> handleResponse(
                new FutureResponsePacket(id, QUERY.response().getPacketId(), new byte[0]), peer));
        assertTrue(replies.isEmpty());
        handleResponse(answer(id), peer);
        handleResponse(answer(id), peer);
        main.forEach(Runnable::run);
        assertEquals(List.of(new Answer(43)), replies);
    }

    @Test
    void routesByIdentityInBothDirectionsAndDoesNotReplaceBindings() {
        bind(QUERY, (query, source) -> new Answer(source == peer ? query.value() + 1 : -1));
        assertThrows(IllegalStateException.class, () -> bind(QUERY, (ignored, context) -> new Answer(0)));
        var request = request(peer);
        handleRequest(request, peer, response -> handleResponse(response, peer));
        assertEquals(List.of(new Answer(43)), replies);
        bind(CHECK, (check, context) -> new Result(!check.value()));
        var results = new ArrayList<Result>();
        var check = new Check(true);
        sendRequest(NetworkSystem.clientboundRpc(check), check, results::add, 1000, peer, main::add,
                outbound -> handleRequest(outbound, peer, response -> handleResponse(response, peer)));
        assertEquals(List.of(new Result(false)), results);
        assertSame(QUERY, NetworkSystem.getPacketTypeById(QUERY.getPacketId()));
        assertSame(QUERY, NetworkSystem.getPacketType(Query.class));
        assertFalse(QUERY.acceptsOuter(PacketFlow.SERVERBOUND));
        assertFalse(QUERY.response().acceptsOuter(PacketFlow.CLIENTBOUND));
        assertTrue(CHECK.accepts(PacketFlow.CLIENTBOUND));
        assertTrue(CHECK.response().accepts(PacketFlow.SERVERBOUND));
        handleRequest(new FutureRequestPacket(45, QUERY.response().getPacketId(), new byte[0]), peer, ignored -> fail());
    }

    @Test
    void reconnectAndFailedSendCannotLeaveLiveCallbacks() {
        var old = request(peer);
        queueTimeouts();
        cancelPending();
        var next = listener();
        var fresh = request(next);
        handleResponse(answer(old.futureId()), peer);
        handleResponse(answer(fresh.futureId()), peer);
        main.forEach(Runnable::run);
        assertTrue(replies.isEmpty());
        handleResponse(answer(fresh.futureId()), next);
        assertEquals(List.of(new Answer(43)), replies);
        main.clear();
        assertThrows(IllegalArgumentException.class, () -> sendRequest(QUERY, new Query(1), replies::add,
                100, peer, main::add, ignored -> { throw new IllegalArgumentException(); }));
        queueTimeouts();
        assertTrue(main.isEmpty());
    }

    @Test
    void executorRejectionRetiresTheWaiter() {
        var id = new AtomicInteger();
        sendRequest(QUERY, new Query(1), replies::add, 100, peer,
                ignored -> { throw new RejectedExecutionException(); }, sent -> id.set(sent.futureId()));
        queueTimeouts();
        handleResponse(answer(id.get()), peer);
        assertTrue(replies.isEmpty());
    }

    @Test
    void failedRegistrationDoesNotReserveAnRpcAndClearPermitsRebinding() {
        assertThrows(NullPointerException.class, () -> bind(QUERY, null));
        bind(QUERY, (query, context) -> new Answer(query.value() + 1));
        assertThrows(IllegalStateException.class, () -> bind(QUERY, (ignored, context) -> new Answer(-1)));
        handleRequest(request(peer), peer, response -> handleResponse(response, peer));
        clear();
        bind(QUERY, (ignored, context) -> new Answer(44));
        handleRequest(request(peer), peer, response -> handleResponse(response, peer));
        assertEquals(List.of(new Answer(43), new Answer(44)), replies);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void rejectsWrongErasedHandlersAndNullRepliesBeforeEncodingOrSending() {
        BiFunction wrong = (ignored, context) -> new Result(true);
        bind(QUERY, wrong);
        var request = request(peer);
        var error = assertThrows(IllegalArgumentException.class, () -> handleRequest(request, peer, ignored -> fail()));
        for (var type : List.of(Query.class, Answer.class, Result.class)) {
            assertTrue(error.getMessage().contains(type.getName()), error::getMessage);
        }
        clear();
        bind(QUERY, (ignored, context) -> null);
        assertThrows(IllegalArgumentException.class, () -> handleRequest(request, peer, ignored -> fail()));
        assertThrows(IllegalArgumentException.class, () -> sendRequest(QUERY, new Check(true), replies::add,
                1000, peer, main::add, ignored -> fail()));
        queueTimeouts();
        assertTrue(main.isEmpty());
    }

    @Test
    void concurrentBindingHasOneWinnerAndLosersCannotReplaceIt() throws Exception {
        var barrier = new CyclicBarrier(8);
        var sequence = new AtomicInteger();
        var winners = new ArrayList<Answer>();
        try (var pool = Executors.newFixedThreadPool(8)) {
            Callable<Answer> attempt = () -> {
                var answer = new Answer(sequence.incrementAndGet());
                barrier.await();
                try {
                    bind(QUERY, (ignored, context) -> answer);
                    return answer;
                } catch (IllegalStateException duplicate) {
                    assertTrue(duplicate.getMessage().contains(Query.class.getName()));
                    return null;
                }
            };
            for (var job : pool.invokeAll(Collections.nCopies(8, attempt))) {
                var winner = job.get();
                if (winner != null) winners.add(winner);
            }
        }
        assertEquals(1, winners.size());
        handleRequest(request(peer), peer, response -> handleResponse(response, peer));
        assertEquals(winners, replies);
    }
}
