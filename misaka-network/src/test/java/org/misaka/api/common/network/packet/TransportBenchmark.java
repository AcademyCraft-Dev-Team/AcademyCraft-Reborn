package org.misaka.api.common.network.packet;

import com.sun.management.ThreadMXBean;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import org.misaka.api.common.network.NetworkManager;
import org.misaka.api.common.network.annotation.SubscribePacket;
import java.util.function.Consumer;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.zip.Deflater;

public final class TransportBenchmark {
    private static final ThreadMXBean ALLOC = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final StreamCodec<ByteBuf, Long> CODEC = StreamCodec.of((buf, value) -> {
        for (int i = 0; i < 8; i++) buf.writeLong(value + i);
    }, buf -> {
        long sum = 0;
        for (int i = 0; i < 8; i++) sum += buf.readLong();
        return sum;
    });
    private static final ByteBuf OUTPUT = Unpooled.buffer(8192);
    private static final byte[] DATA = PacketBytes.encode(CODEC, 11L);
    private static final PacketProcessor PROCESSOR = new PacketProcessor(Thread.currentThread());
    private static final NetworkManager<Clientbound, Object> MANAGER = new NetworkManager<>(Clientbound.class, Object.class);
    private static final Object CONTEXT = new Object();
    private static final TransportTest.Signal SIGNAL = new TransportTest.Signal();
    private static final ReentrantReadWriteLock LOCK = new ReentrantReadWriteLock();
    private static final ConcurrentHashMap<Class<?>, List<Consumer<TransportTest.Signal>>> LEGACY = new ConcurrentHashMap<>();
    private static volatile long sink;

    @SubscribePacket
    public static void receive(TransportTest.Signal packet) {
        sink++;
    }

    private static void encode(boolean current, int recipients) {
        OUTPUT.clear();
        byte[] shared = current ? PacketBytes.encode(CODEC, 11L) : null;
        for (int i = 0; i < recipients; i++) {
            VarInt.write(OUTPUT, 17);
            if (current) {
                OUTPUT.writeBytes(shared);
            } else {
                var buffer = Unpooled.buffer();
                CODEC.encode(buffer, 11L);
                var copy = buffer.copy();
                OUTPUT.writeBytes(copy);
                copy.release();
                buffer.release();
            }
        }
        sink = OUTPUT.getLong(OUTPUT.writerIndex() - 8);
    }

    private static void decode(boolean current) {
        OUTPUT.clear().writeBytes(DATA);
        if (current) {
            sink = PacketBytes.decode(CODEC, PacketBytes.read(OUTPUT));
        } else {
            var buffer = OUTPUT.readBytes(OUTPUT.readableBytes());
            sink = CODEC.decode(buffer);
            buffer.release();
        }
    }

    private static void dispatch(boolean current) {
        if (current) {
            MANAGER.dispatchPacket(SIGNAL, CONTEXT);
        } else {
            List<Consumer<TransportTest.Signal>> handlers;
            LOCK.readLock().lock();
            try {
                handlers = new ArrayList<>(LEGACY.get(SIGNAL.getClass()));
            } finally {
                LOCK.readLock().unlock();
            }
            for (var handler : handlers) handler.accept(SIGNAL);
        }
    }

    private static void schedule(boolean current) {
        int jobs = current ? 1 : 8;
        for (int i = 0; i < jobs; i++) {
            int count = 8 / jobs;
            PROCESSOR.scheduleIfPossible(() -> {
                for (int j = 0; j < count; j++) sink++;
            });
        }
        PROCESSOR.processQueuedPackets();
    }

    private interface Operation { void run(boolean current); }

    private static void measure(String name, int n, Operation operation) {
        long[][] times = new long[2][9];
        long[][] allocated = new long[2][9];
        for (int r = -5; r < 9; r++) {
            for (int k = 0; k < 2; k++) {
                int mode = (r + k) & 1;
                long before = ALLOC.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                for (int i = 0; i < n; i++) operation.run(mode == 1);
                long elapsed = System.nanoTime() - start;
                long bytes = ALLOC.getCurrentThreadAllocatedBytes() - before;
                if (r >= 0) {
                    times[mode][r] = elapsed;
                    allocated[mode][r] = bytes;
                }
            }
        }
        for (int mode = 0; mode < 2; mode++) {
            Arrays.sort(times[mode]);
            Arrays.sort(allocated[mode]);
            System.out.printf(Locale.ROOT, "%s %s ns=%.2f allocated=%.2f%n", name, mode == 0 ? "baseline" : "current",
                    times[mode][4] / (double) n, allocated[mode][4] / (double) n);
        }
    }

    private static int framed(ByteBuf data, boolean compression) {
        int size = data.readableBytes();
        if (compression && size >= 256) {
            var deflater = new Deflater();
            try {
                deflater.setInput(data.array(), data.arrayOffset() + data.readerIndex(), size);
                deflater.finish();
                size = VarInt.getByteSize(size) + deflater.deflate(new byte[size + 128]);
                if (!deflater.finished()) throw new AssertionError();
            } finally {
                deflater.end();
            }
        } else if (compression) {
            size++;
        }
        return VarInt.getByteSize(size) + size;
    }

    private static void frameSizes() {
        var input = new FriendlyByteBuf(Unpooled.buffer());
        var output = new FriendlyByteBuf(OUTPUT);
        try {
            input.writeVarInt(8);
            int raw = 0;
            int compressed = 0;
            for (int i = 0; i < 8; i++) {
                output.clear();
                output.writeVarInt(0);
                output.writeVarInt(17);
                CODEC.encode(output, (long) i + 11);
                raw += framed(output, false);
                compressed += framed(output, true);
                input.writeVarInt(65);
                input.writeBytes(output, 1, 65);
            }
            var batch = ClientboundBatch.CODEC.decode(input);
            output.clear();
            output.writeVarInt(1);
            output.writeIdentifier(ClientboundBatch.CHANNEL.type().id());
            ClientboundBatch.CODEC.encode(output, batch);
            System.out.printf("frames 8 -> 1 raw %d -> %d zlib256 %d -> %d%n",
                    raw, framed(output, false), compressed, framed(output, true));
        } finally {
            input.release();
        }
    }

    public static void main(String[] args) {
        MANAGER.register(TransportBenchmark.class);
        LEGACY.put(SIGNAL.getClass(), new ArrayList<>(List.of(TransportBenchmark::receive)));
        try {
            frameSizes();
            measure("encode64", 50_000, mode -> encode(mode, 1));
            measure("decode64", 50_000, TransportBenchmark::decode);
            measure("dispatch1", 200_000, TransportBenchmark::dispatch);
            measure("encode64x8", 10_000, mode -> encode(mode, 8));
            measure("queue8", 30_000, TransportBenchmark::schedule);
        } finally {
            PROCESSOR.close();
            OUTPUT.release();
        }
    }
}
