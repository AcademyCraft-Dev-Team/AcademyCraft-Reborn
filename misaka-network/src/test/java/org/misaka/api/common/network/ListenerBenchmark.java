package org.misaka.api.common.network;

import com.sun.management.ThreadMXBean;
import net.minecraft.network.codec.StreamCodec;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.future.AbstractFutureManager;
import org.misaka.api.common.network.packet.Clientbound;
import org.misaka.api.common.network.packet.PacketRegistry;
import org.misaka.api.common.network.packet.ServerboundRequest;
import org.misaka.api.common.network.packet.ServerboundRpc;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

public final class ListenerBenchmark {
    private static final ThreadMXBean ALLOC = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final NetworkManager<Clientbound, Object> MANAGER = new NetworkManager<>(Clientbound.class, Object.class);
    private static final Object CONTEXT = new Object();
    private static final Listener TARGET = new Listener();
    private static final A SIGNAL = new A();
    private static final Clientbound[] MIXED = {new C(), new F(), SIGNAL, new G(), new H(), new D(), new B(), new E()};
    private static long calls;

    public record A() implements Clientbound {}
    public record B() implements Clientbound {}
    public record C() implements Clientbound {}
    public record D() implements Clientbound {}
    public record E() implements Clientbound {}
    public record F() implements Clientbound {}
    public record G() implements Clientbound {}
    public record H() implements Clientbound {}

    public static final class Listener {
        @SubscribePacket public void receive(A packet) { calls++; }
    }

    public static final class Mixed {
        @SubscribePacket public static void receive(A packet) { calls++; }
        @SubscribePacket public static void receive(B packet, Object context) { calls++; }
        @SubscribePacket public static void receive(C packet) { calls++; }
        @SubscribePacket public static void receive(D packet, Object context) { calls++; }
        @SubscribePacket public static void receive(E packet) { calls++; }
        @SubscribePacket public static void receive(F packet, Object context) { calls++; }
        @SubscribePacket public static void receive(G packet) { calls++; }
        @SubscribePacket public static void receive(H packet, Object context) { calls++; }
    }

    public static final class Empty {
        public void receive(A packet) {}
        public void receive(B packet) {}
        public void receive(C packet) {}
        public void receive(D packet) {}
    }

    private record Query() implements ServerboundRequest<Answer> {}
    private record Answer() {}

    private static final class Futures extends AbstractFutureManager<Object> {
        private final ServerboundRpc<Query, Answer> rpc = new PacketRegistry("bench").serverboundRpc(
                "query", Query.class, () -> StreamCodec.unit(new Query()),
                "answer", Answer.class, () -> StreamCodec.unit(new Answer()));

        void cycle() {
            bind(rpc, (_, _) -> new Answer());
            clear();
        }
    }

    private static void cycle() {
        MANAGER.register(TARGET);
        MANAGER.unregister(TARGET);
    }

    private static void measure(String name, int n, Runnable operation) {
        var times = new long[9];
        var bytes = new long[9];
        for (int round = -5; round < 9; round++) {
            long base = ALLOC.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (int i = 0; i < n; i++) operation.run();
            long elapsed = System.nanoTime() - start;
            long allocated = ALLOC.getCurrentThreadAllocatedBytes() - base;
            if (round >= 0) {
                times[round] = elapsed;
                bytes[round] = allocated;
            }
        }
        Arrays.sort(times);
        Arrays.sort(bytes);
        report(name, n, times[4], bytes[4]);
    }

    private static void report(String name, int n, long elapsed, long bytes) {
        System.out.printf(Locale.ROOT, "%s ns=%.2f B=%.2f%n", name, (double) elapsed / n, (double) bytes / n);
    }

    private static void memory(String name, Runnable operation) {
        var classes = ManagementFactory.getClassLoadingMXBean();
        var meta = ManagementFactory.getMemoryPoolMXBeans().stream()
                .filter(pool -> pool.getName().equals("Metaspace")).findFirst().orElseThrow();
        var loaded = new long[5];
        var unloaded = new long[5];
        var used = new long[5];
        for (int round = 0; round < 5; round++) {
            int n = round == 0 ? 1_000 : 2_500;
            for (int i = 0; i < n; i++) operation.run();
            System.gc();
            used[round] = meta.getUsage().getUsed();
            loaded[round] = classes.getTotalLoadedClassCount();
            unloaded[round] = classes.getUnloadedClassCount();
        }
        for (int i = 1; i < 5; i++) {
            System.out.printf(Locale.ROOT, "%s n=%d loaded=%d unloaded=%d metaDelta=%d%n", name, i * 2500,
                    loaded[i] - loaded[0], unloaded[i] - unloaded[0], used[i] - used[0]);
        }
        MANAGER.dispatchPacket(SIGNAL, CONTEXT);
        if (calls != 0) throw new AssertionError("Listener still registered");
    }

    public static void main(String[] args) {
        if (args.length > 0) {
            switch (args[0]) {
                case "cycle" -> memory("cycle", ListenerBenchmark::cycle);
                case "rpc" -> memory("rpc", new Futures()::cycle);
                default -> throw new IllegalArgumentException("Expected cycle or rpc");
            }
            return;
        }
        long base = ALLOC.getCurrentThreadAllocatedBytes();
        long start = System.nanoTime();
        MANAGER.register(TARGET);
        report("first", 1, System.nanoTime() - start, ALLOC.getCurrentThreadAllocatedBytes() - base);
        measure("duplicate", 300_000, () -> MANAGER.register(TARGET));
        int n = 1_000_000;
        measure("dispatch1", n, () -> MANAGER.dispatchPacket(SIGNAL, CONTEXT));
        if (calls != 14L * n) throw new AssertionError(calls);
        MANAGER.unregister(TARGET);
        var empty = new Empty();
        measure("empty", 100_000, () -> MANAGER.register(empty));
        measure("cycle", 50_000, ListenerBenchmark::cycle);
        measure("rpc", 50_000, new Futures()::cycle);
        MANAGER.register(Mixed.class);
        calls = 0;
        measure("dispatch8", n, new Runnable() {
            int index;
            @Override public void run() { MANAGER.dispatchPacket(MIXED[index++ & 7], CONTEXT); }
        });
        if (calls != 14L * n) throw new AssertionError(calls);
    }
}
