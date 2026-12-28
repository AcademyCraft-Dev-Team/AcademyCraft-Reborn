package org.academy.api.common.util;

import org.jspecify.annotations.Nullable;

import java.util.NoSuchElementException;

public final class ScopedBinding<T extends @Nullable Object> {
    private final ThreadLocal<@Nullable Scope<T>> active = new ThreadLocal<>();

    private ScopedBinding() {
    }

    public static <T extends @Nullable Object> ScopedBinding<T> newInstance() {
        return new ScopedBinding<>();
    }

    public static <T extends @Nullable Object> Scope<T> where(ScopedBinding<T> key, T value) {
        return new Scope<>(key, value);
    }

    public boolean isBound() {
        return active.get() != null;
    }

    public T get() {
        var scope = active.get();
        if (scope == null) throw new NoSuchElementException();
        return scope.value();
    }

    public record Scope<T extends @Nullable Object>(ScopedBinding<T> key, T value) {
        public void run(Runnable action) {
            call(() -> {
                action.run();
                return null;
            });
        }

        public <R extends @Nullable Object, E extends Throwable> R call(Operation<R, E> action) throws E {
            var binding = key.active;
            var previous = binding.get();
            binding.set(this);
            try {
                return action.apply();
            } finally {
                if (previous == null) binding.remove();
                else binding.set(previous);
            }
        }
    }

    @FunctionalInterface
    public interface Operation<R extends @Nullable Object, E extends Throwable> {
        R apply() throws E;
    }
}
