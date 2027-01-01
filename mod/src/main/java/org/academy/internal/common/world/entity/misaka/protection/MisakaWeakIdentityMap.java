package org.academy.internal.common.world.entity.misaka.protection;

import org.jspecify.annotations.Nullable;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

final class MisakaWeakIdentityMap<K, V> {
    private final ReferenceQueue<K> collected = new ReferenceQueue<>();
    private final Map<Key<K>, V> entries = new HashMap<>();

    @Nullable V get(K key) {
        drain();
        return entries.get(new Key<>(key, null));
    }

    boolean containsKey(K key) {
        drain();
        return entries.containsKey(new Key<>(key, null));
    }

    void put(K key, V value) {
        drain();
        entries.put(new Key<>(key, collected), value);
    }

    void remove(K key) {
        drain();
        entries.remove(new Key<>(key, null));
    }

    void removeIf(Predicate<K> predicate) {
        drain();
        entries.keySet().removeIf(key -> {
            K entity = key.get();
            return entity == null || predicate.test(entity);
        });
    }

    private void drain() {
        for (var key = collected.poll(); key != null; key = collected.poll()) entries.remove(key);
    }

    private static final class Key<T> extends WeakReference<T> {
        private final int hash;

        private Key(T object, @Nullable ReferenceQueue<T> queue) {
            super(object, queue);
            hash = System.identityHashCode(object);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            return other instanceof Key<?> key && get() != null && get() == key.get();
        }
    }
}
