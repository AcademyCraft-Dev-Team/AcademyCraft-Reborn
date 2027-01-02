package org.academy.api.common.util;

import org.jspecify.annotations.Nullable;

import java.util.NoSuchElementException;
import java.util.Objects;

public final class ScopedBinding<T> {
    private final ThreadLocal<T> local = new ThreadLocal<>();

    private ScopedBinding() {}

    public static <T> ScopedBinding<T> newInstance() {
        return new ScopedBinding<>();
    }

    public T get() {
        var value = local.get();
        if (value == null) throw new NoSuchElementException();
        return value;
    }

    public T orElse(T fallback) {
        var value = local.get();
        return value == null ? fallback : value;
    }

    public boolean isBound() {
        return local.get() != null;
    }

    public static <T> Carrier<T> where(ScopedBinding<T> key, T value) {
        return new Carrier<>(key, Objects.requireNonNull(value));
    }

    @FunctionalInterface
    public interface Operation<R extends @Nullable Object, E extends Exception> {
        R get() throws E;
    }

    public static final class Carrier<T> {
        private final ScopedBinding<T> key;
        private final T value;

        private Carrier(ScopedBinding<T> key, T value) {
            this.key = key;
            this.value = value;
        }

        public <R extends @Nullable Object, E extends Exception> R call(Operation<R, E> action) throws E {
            var previous = key.local.get();
            key.local.set(value);
            try {
                return action.get();
            } finally {
                if (previous == null) key.local.remove();
                else key.local.set(previous);
            }
        }

        public void run(Runnable action) {
            call(() -> {
                action.run();
                return true;
            });
        }
    }
}
