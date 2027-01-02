package org.misaka.api.common.network;

import org.junit.jupiter.api.Test;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Clientbound;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.common.network.packet.ServerboundRequest;
import org.misaka.internal.ListenerFactory;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class ListenerRegistrationTest {
    public record Signal() implements Clientbound {}
    public record Other() implements Serverbound {}
    public record Context(int value) {}
    public record Both() implements Serverbound, Clientbound {}
    public record Request() implements Clientbound, ServerboundRequest<String> {}
    private record HiddenPacket() implements Clientbound {}
    private record HiddenContext() {}

    private static final Signal SIGNAL = new Signal();
    private static final Context CONTEXT = new Context(3);

    public static final class Receiver {
        static int shared;
        int count;

        @SubscribePacket public static void listen(Signal packet) { shared++; }
        @SubscribePacket public static void listen(Signal packet, Context context) { shared += context.value(); }
        @SubscribePacket public void receive(Signal packet) { count++; }
        @SubscribePacket public void receive(Signal packet, Context context) { count += context.value(); }

        @Override public boolean equals(Object other) { return other instanceof Receiver; }
        @Override public int hashCode() { return 1; }
    }

    @Test
    void linkedClassesAreSharedButReceiversAndManagersAreIndependent() {
        var a = new Receiver();
        var b = new Receiver();
        var first = ListenerFactory.packetHandlers(Receiver.class, a, Clientbound.class, Context.class);
        var second = ListenerFactory.packetHandlers(Receiver.class, b, Clientbound.class, Context.class);
        var statics = ListenerFactory.packetHandlers(Receiver.class, null, Clientbound.class, Context.class);
        assertEquals(2, first.size());
        assertEquals(2, statics.size());
        assertSame(statics, ListenerFactory.packetHandlers(Receiver.class, null, Clientbound.class, Context.class));
        for (int i = 0; i < first.size(); i++) {
            var left = first.get(i).handler();
            var right = second.get(i).handler();
            assertNotSame(left, right);
            assertSame(left.getClass(), right.getClass());
        }
        var manager = new NetworkManager<>(Clientbound.class, Context.class);
        var other = new NetworkManager<>(Clientbound.class, Context.class);
        Receiver.shared = 0;
        manager.register(Receiver.class);
        manager.register(Receiver.class);
        manager.register(a);
        manager.register(b);
        manager.register(b);
        other.register(Receiver.class);
        other.register(a);
        manager.dispatchPacket(SIGNAL, CONTEXT);
        manager.unregister(Receiver.class);
        manager.unregister(b);
        manager.unregister(b);
        manager.dispatchPacket(SIGNAL, CONTEXT);
        other.dispatchPacket(SIGNAL, CONTEXT);
        assertEquals(8, Receiver.shared);
        assertEquals(12, a.count);
        assertEquals(4, b.count);
        manager.register(b);
        manager.dispatchPacket(SIGNAL, CONTEXT);
        assertEquals(8, b.count);
    }

    public static final class Partial {
        static int calls;
        @SubscribePacket public static void good(Signal signal) { calls++; }
        @SubscribePacket public static void bad() {}
        @SubscribePacket public void ok(Signal signal) { calls++; }
        @SubscribePacket public void wrongSide(Other other) {}
    }

    @Test
    void failuresNeverPublishHandlersOrMarkTheTargetAsRegistered() {
        var manager = new NetworkManager<>(Clientbound.class, Context.class);
        var stable = new Receiver();
        var invalid = new Partial();
        manager.register(stable);
        for (int i = 0; i < 2; i++) {
            assertInvalid("bad", () -> manager.register(Partial.class));
            assertInvalid("wrongSide", () -> manager.register(invalid));
            manager.dispatchPacket(SIGNAL, CONTEXT);
        }
        assertEquals(0, Partial.calls);
        assertEquals(8, stable.count);
    }

    public static final class WrongReturn { @SubscribePacket public int bad(Signal signal) { return 1; } }
    public static final class WrongArity { @SubscribePacket public void bad(Signal signal, Context a, Context b) {} }
    public static final class WrongPacket { @SubscribePacket public void bad(Object signal) {} }
    public static final class WrongDirection { @SubscribePacket public void bad(Both signal) {} }
    public static final class WrongPurpose { @SubscribePacket public void bad(Request signal) {} }
    public static final class WrongContext { @SubscribePacket public void bad(Signal signal, int context) {} }
    public static final class HiddenMethod { @SubscribePacket private void bad(Signal signal) {} }
    private static final class HiddenOwner { @SubscribePacket public void bad(Signal signal) {} }
    public static final class HiddenParameter { @SubscribePacket public void bad(HiddenPacket signal) {} }
    public static final class HiddenSecond { @SubscribePacket public void bad(Signal signal, HiddenContext context) {} }

    private static void assertInvalid(String text, Runnable action) {
        var error = assertThrows(IllegalArgumentException.class, action::run);
        assertTrue(error.getMessage().contains(text), error::getMessage);
    }

    @Test
    void errorsNameTheOffendingMethodOrReceiverBeforeDispatch() {
        var manager = new NetworkManager<>(Clientbound.class, Context.class);
        for (var target : new Object[]{new WrongReturn(), new WrongArity(), new WrongPacket(), new WrongDirection(),
                new WrongPurpose(), new WrongContext(), new HiddenMethod(), new HiddenOwner(), new HiddenParameter(),
                new HiddenSecond()}) {
            assertInvalid(target.getClass().getName() + ".bad", () -> manager.register(target));
        }
        assertInvalid("receiver", () -> ListenerFactory.packetHandlers(Receiver.class, SIGNAL, Clientbound.class, Context.class));
        manager.register(Receiver.class);
        assertInvalid("context", () -> new NetworkManager<>(Clientbound.class, String.class).register(Receiver.class));
        assertInvalid("Serverbound", () -> new NetworkManager<>(Serverbound.class, Context.class).register(Receiver.class));
    }

    interface Generic<T> { void receive(T value); }

    public static class Concrete implements Generic<Signal> {
        int calls;
        @Override @SubscribePacket public void receive(Signal signal) { calls++; }
    }

    public static final class Child extends Concrete {}

    @Test
    void ignoresSyntheticBridgesAndInheritedMethodsAndCachesEmptyResults() {
        assertTrue(Arrays.stream(Concrete.class.getDeclaredMethods()).anyMatch(method -> method.isBridge() && method.isSynthetic()));
        var manager = new NetworkManager<>(Clientbound.class, Context.class);
        var parent = new Concrete();
        var child = new Child();
        manager.register(parent);
        manager.register(child);
        manager.dispatchPacket(SIGNAL, CONTEXT);
        assertEquals(1, parent.calls);
        assertEquals(0, child.calls);
        var empty = ListenerFactory.packetHandlers(Child.class, child, Clientbound.class, Context.class);
        assertTrue(empty.isEmpty());
        assertSame(empty, ListenerFactory.packetHandlers(Child.class, new Child(), Clientbound.class, Context.class));
    }

    public record FollowUp() implements Clientbound {}

    public static final class SwitchingReceiver {
        Runnable action = () -> {};
        int signals;
        int followUps;

        @SubscribePacket public void onSignal(Signal signal) {
            signals++;
            action.run();
        }

        @SubscribePacket public void onFollowUp(FollowUp packet, Context context) {
            followUps += context.value();
        }
    }

    @Test
    void nestedDispatchSeesReplacementWhileOuterDispatchFinishesItsSnapshot() {
        var manager = new NetworkManager<>(Clientbound.class, Context.class);
        var first = new SwitchingReceiver();
        var removed = new SwitchingReceiver();
        var added = new SwitchingReceiver();
        manager.register(first);
        manager.register(removed);
        first.action = () -> {
            manager.unregister(first);
            manager.unregister(removed);
            manager.register(added);
            manager.dispatchPacket(new FollowUp(), CONTEXT);
        };
        manager.dispatchPacket(SIGNAL, CONTEXT);
        assertEquals(1, first.signals);
        assertEquals(1, removed.signals);
        assertEquals(0, added.signals);
        assertEquals(0, first.followUps);
        assertEquals(0, removed.followUps);
        assertEquals(3, added.followUps);
        manager.dispatchPacket(SIGNAL, CONTEXT);
        assertEquals(1, added.signals);
        manager.unregister(added);
        manager.dispatchPacket(new FollowUp(), CONTEXT);
        assertEquals(3, added.followUps);
    }

    public static final class ConcurrentListener {
        final AtomicInteger calls = new AtomicInteger();
        @SubscribePacket public void receive(Signal packet) { calls.incrementAndGet(); }
    }

    @Test
    void concurrentFirstUseSharesTheLinkAcrossManagers() throws Exception {
        var barrier = new CyclicBarrier(8);
        var manager = new NetworkManager<>(Clientbound.class, Context.class);
        var target = new ConcurrentListener();
        try (var pool = Executors.newFixedThreadPool(8)) {
            var jobs = pool.invokeAll(Collections.nCopies(8, () -> {
                var receiver = new ConcurrentListener();
                barrier.await();
                var binding = ListenerFactory.packetHandlers(ConcurrentListener.class, receiver, Clientbound.class, Context.class).getFirst();
                manager.register(target);
                return binding.handler().getClass();
            }));
            for (var job : jobs) assertSame(jobs.getFirst().get(), job.get());
        }
        manager.dispatchPacket(SIGNAL, CONTEXT);
        assertEquals(1, target.calls.get());
    }

    @Test
    void dispatchSeesTheWholeGroupDuringConcurrentRegistrationAndRemoval() throws Exception {
        var manager = new NetworkManager<>(Clientbound.class, Context.class);
        var target = new Receiver();
        var stable = new Receiver();
        manager.register(stable);
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var writer = pool.submit(() -> {
                barrier.await();
                for (int i = 0; i < 5_000; i++) {
                    manager.register(target);
                    manager.unregister(target);
                }
                return true;
            });
            barrier.await();
            for (int i = 0; i < 20_000; i++) {
                var before = target.count;
                manager.dispatchPacket(SIGNAL, CONTEXT);
                assertTrue(target.count == before || target.count == before + 4);
            }
            writer.get();
        }
        assertEquals(80_000, stable.count);
    }
}
