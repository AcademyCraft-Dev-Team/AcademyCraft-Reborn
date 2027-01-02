package org.misaka.api.common.network.packet;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.PacketListener;
import net.minecraft.network.codec.StreamCodec;
import org.junit.jupiter.api.Test;
import org.misaka.api.common.network.NetworkManager;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

public class TransportTest {
    private static final StreamCodec<ByteBuf, Integer> INT = StreamCodec.of(ByteBuf::writeInt, ByteBuf::readInt);

    @Test
    void nestedEncodingCannotCorruptAnEarlierOrOuterFrame() {
        var initial = PacketBytes.encode(INT, 17);
        var outer = PacketBytes.encode(StreamCodec.<ByteBuf, Integer>of((buf, i) -> {
            buf.writeInt(i);
            buf.writeBytes(PacketBytes.encode(INT, i + 1));
        }, ByteBuf::readInt), 23);
        assertEquals(17, PacketBytes.decode(INT, initial));
        assertArrayEquals(new byte[]{0, 0, 0, 23, 0, 0, 0, 24}, outer);
        assertThrows(IllegalArgumentException.class, () -> PacketBytes.encode(
                StreamCodec.<ByteBuf, Integer>of((buf, i) -> {
                    buf.writeInt(i);
                    throw new IllegalArgumentException();
                }, ByteBuf::readInt), 42));
        assertArrayEquals(initial, PacketBytes.encode(INT, 17));
    }

    @Test
    void retainedAndOversizedBuffersAreNotRecycledAndReadersAreReleased() {
        var retained = new AtomicReference<ByteBuf>();
        var codec = StreamCodec.<ByteBuf, Integer>of((buf, i) -> {
            buf.writeZero(i);
            retained.set(buf.retain());
        }, ByteBuf::readInt);
        PacketBytes.encode(codec, 16);
        assertEquals(1, retained.get().refCnt());
        PacketBytes.encode(INT, 12);
        assertEquals(0, retained.get().readInt());
        assertTrue(retained.get().release());
        PacketBytes.encode(StreamCodec.<ByteBuf, Integer>of((buf, i) -> {
            buf.writeZero(i);
            retained.set(buf);
        }, ByteBuf::readInt), 100_000);
        assertEquals(0, retained.get().refCnt());
        assertThrows(IndexOutOfBoundsException.class, () -> PacketBytes.decode(
                StreamCodec.<ByteBuf, Integer>of(ByteBuf::writeInt, buf -> {
                    retained.set(buf);
                    assertTrue(buf.isReadOnly());
                    return buf.readInt();
                }), new byte[]{1}));
        assertEquals(0, retained.get().refCnt());
    }

    @Test
    void localAndRemoteReadsDoNotConsumeOrRetainTheOriginalBuffer() throws Exception {
        var input = Unpooled.directBuffer().writeByte(7).writeInt(91);
        var packet = new S2CPacket(input);
        assertFalse(input.isReadable());
        assertTrue(input.release());
        try (var executor = Executors.newFixedThreadPool(4)) {
            var jobs = executor.invokeAll(Collections.nCopies(100, () -> {
                var out = Unpooled.buffer();
                try {
                    packet.write(out);
                    assertEquals(7, out.readByte());
                    assertEquals(91, out.readInt());
                    assertFalse(out.isReadable());
                    return true;
                } finally {
                    out.release();
                }
            }));
            for (var job : jobs) assertEquals(true, job.get());
        }
    }

    @Test
    void batchFramesRoundTripAndSplitByCountAndBytes() {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeVarInt(2);
            buf.writeVarInt(2).writeByte(7).writeByte(11);
            buf.writeVarInt(1).writeByte(8);
            var batch = ClientboundBatch.CODEC.decode(buf);
            assertFalse(buf.isReadable());
            buf.clear();
            ClientboundBatch.CODEC.encode(buf, batch);
            assertArrayEquals(new byte[]{2, 2, 7, 11, 1, 8}, ByteBufUtil.getBytes(buf));
            buf.clear().writeByte(3);
            assertEquals(64, ClientboundBatch.nextEnd(Collections.nCopies(90, new S2CPacket(buf)), 0));
            buf.clear().writeByte(3).writeZero(140_000);
            assertEquals(1, ClientboundBatch.nextEnd(Collections.nCopies(3, new S2CPacket(buf)), 0));
            buf.clear().writeByte(3).writeZero(ClientboundBatch.MAX_BYTES);
            assertEquals(2, ClientboundBatch.nextEnd(Collections.nCopies(3, new S2CPacket(buf)), 1));
        } finally {
            buf.release();
        }
    }

    @Test
    void rejectsInvalidFrameBeforeDispatch() {
        for (var data : new byte[][]{{0}, {1}, {65}, {2, 0}, {2, 3, 4}, {2, 1, 4, 1, 4, 8},
                {2, 1, -128, 1, 1}, new byte[ClientboundBatch.MAX_BYTES + 1]}) {
            var input = new FriendlyByteBuf(Unpooled.wrappedBuffer(data));
            try {
                assertThrows(RuntimeException.class, () -> ClientboundBatch.CODEC.decode(input));
            } finally {
                input.release();
            }
        }
    }

    public static final class Signal implements Clientbound {}

    public static final class Group {
        private int calls;

        @SubscribePacket public void first(Signal signal) { calls++; }
        @SubscribePacket public void second(Signal signal, PacketListener peer) { calls++; }

        @Override public boolean equals(Object other) { return other instanceof Group; }
        @Override public int hashCode() { return 0; }
    }

    @Test
    void unregisterRemovesAllMethodsOfOnlyTheIdenticalReceiver() {
        var manager = new NetworkManager<>(Clientbound.class, PacketListener.class);
        var first = new Group();
        var middle = new Group();
        var last = new Group();
        manager.register(first);
        manager.register(middle);
        manager.register(last);
        manager.dispatchPacket(new Signal(), listener());
        manager.unregister(middle);
        manager.dispatchPacket(new Signal(), listener());
        assertEquals(4, first.calls);
        assertEquals(2, middle.calls);
        assertEquals(4, last.calls);
    }

    public static final class Listener {
        final AtomicInteger calls = new AtomicInteger();
        Runnable action = () -> {};

        @SubscribePacket public void receive(Signal signal) {
            calls.incrementAndGet();
            action.run();
        }
    }

    @Test
    void registrationIsIdempotentAndMutationsApplyToTheNextDispatch() {
        var manager = new NetworkManager<>(Clientbound.class, PacketListener.class);
        var peer = listener();
        var first = new Listener();
        var second = new Listener();
        manager.register(first);
        manager.register(second);
        manager.register(first);
        first.action = () -> manager.unregister(second);
        manager.dispatchPacket(new Signal(), peer);
        manager.dispatchPacket(new Signal(), peer);
        assertEquals(2, first.calls.get());
        assertEquals(1, second.calls.get());
    }

    @Test
    void concurrentRegistrationDoesNotLoseStableListeners() throws Exception {
        var manager = new NetworkManager<>(Clientbound.class, PacketListener.class);
        var peer = listener();
        var first = new Listener();
        var second = new Listener();
        manager.register(first);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var writer = executor.submit(() -> {
                for (int i = 0; i < 250; i++) {
                    manager.register(second);
                    manager.unregister(second);
                }
            });
            for (int i = 0; i < 5000; i++) manager.dispatchPacket(new Signal(), peer);
            writer.get();
        }
        assertEquals(5000, first.calls.get());
    }

    static PacketListener listener() {
        return (PacketListener) Proxy.newProxyInstance(PacketListener.class.getClassLoader(),
                new Class<?>[]{PacketListener.class}, (proxy, method, args) -> method.getName().equals("isAcceptingMessages"));
    }

    public static final class Reentrant {
        final NetworkManager<Clientbound, PacketListener> manager = new NetworkManager<>(Clientbound.class, PacketListener.class);
        final PacketListener outer = listener();
        final PacketListener inner = listener();
        final List<PacketListener> calls = new ArrayList<>();

        @SubscribePacket
        public void receive(Signal signal, PacketListener listener) {
            calls.add(listener);
            if (listener == outer) manager.dispatchPacket(signal, inner);
            calls.add(listener);
        }
    }

    @Test
    void singletonReentryKeepsSeparateReceiveContexts() {
        var target = new Reentrant();
        target.manager.register(target);
        target.manager.dispatchPacket(new Signal(), target.outer);
        assertEquals(4, target.calls.size());
        assertSame(target.outer, target.calls.get(0));
        assertSame(target.inner, target.calls.get(1));
        assertSame(target.inner, target.calls.get(2));
        assertSame(target.outer, target.calls.get(3));
        assertEquals(0, Signal.class.getDeclaredFields().length);
    }

    @Test
    void wrongSideAndWrongContextAreRejectedAtRegistration() {
        assertThrows(IllegalArgumentException.class,
                () -> new NetworkManager<>(Serverbound.class, PacketListener.class).register(new Listener()));
        assertThrows(IllegalArgumentException.class,
                () -> new NetworkManager<>(Clientbound.class, String.class).register(new Reentrant()));
    }
}
