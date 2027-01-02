package org.academy.internal.common.structure.sable;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

@EventBusSubscriber
public final class SableContainerGuard {
    private static final ThreadLocal<State> STATE = ThreadLocal.withInitial(State::new);
    private static final AtomicLong ENTERED_CALLBACKS = new AtomicLong();

    private SableContainerGuard() {
    }

    public static void enterContainerTick() {
        ENTERED_CALLBACKS.incrementAndGet();
        var state = STATE.get();
        state.depth = Math.incrementExact(state.depth);
    }

    public static void exitContainerTick() {
        var state = STATE.get();
        if (state.depth <= 0) throw new IllegalStateException("Unbalanced Sable container tick guard");
        state.depth--;
    }

    public static boolean inContainerTick() {
        return STATE.get().depth > 0;
    }

    public static long enteredCallbacks() {
        return ENTERED_CALLBACKS.get();
    }

    public static boolean containerMutation(String description, Runnable mutation) {
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(mutation, "mutation");
        var state = STATE.get();
        if (state.depth > 0) {
            state.deferred.addLast(new DeferredMutation(description, mutation));
            AcademyCraft.LOGGER.info("Deferred Sable container mutation to the end of the server tick: {}",
                    description);
            return false;
        }
        mutation.run();
        return true;
    }

    public static <T> Optional<T> containerAllocation(String description, Supplier<T> allocation) {
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(allocation, "allocation");
        if (inContainerTick()) {
            AcademyCraft.LOGGER.error(
                    "Refused a Sable container allocation during container tick iteration: {}", description);
            return Optional.empty();
        }
        return Optional.ofNullable(allocation.get());
    }

    public static int drainDeferred() {
        var state = STATE.get();
        if (state.depth > 0) {
            throw new IllegalStateException("Cannot drain Sable container mutations inside a container tick");
        }
        var drained = 0;
        while (true) {
            var mutation = state.deferred.pollFirst();
            if (mutation == null) return drained;
            try {
                mutation.mutation.run();
                drained++;
            } catch (RuntimeException | LinkageError failure) {
                AcademyCraft.LOGGER.error("Deferred Sable container mutation failed: {}",
                        mutation.description, failure);
            }
        }
    }

    @SubscribeEvent
    public static void serverTick(ServerTickEvent.Post event) {
        drainDeferred();
    }

    @SubscribeEvent
    public static void serverStopped(ServerStoppedEvent event) {
        STATE.get().deferred.clear();
    }

    private record DeferredMutation(String description, Runnable mutation) {
    }

    private static final class State {
        private final Deque<DeferredMutation> deferred = new ArrayDeque<>();
        private int depth;
    }
}
