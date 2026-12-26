package org.academy.internal.common.util;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

import org.jspecify.annotations.Nullable;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.function.Function;

/** Weak identity keys with allocation-free lookups. Values must not retain their keys. */
public final class WeakIdentityMap<K, V> {
    private final Int2ObjectOpenHashMap<Entry<K, V>> buckets = new Int2ObjectOpenHashMap<>();
    private final ReferenceQueue<K> collected = new ReferenceQueue<>();

    public synchronized @Nullable V get(K key) {
        drain();
        var entry = find(Objects.requireNonNull(key));
        return entry == null ? null : entry.value;
    }

    public synchronized V computeIfAbsent(K key, Function<? super K, ? extends V> factory) {
        drain();
        var entry = find(Objects.requireNonNull(key));
        if (entry != null) return entry.value;
        var value = factory.apply(key);
        if (value != null) {
            int hash = System.identityHashCode(key);
            buckets.put(hash, new Entry<>(key, collected, hash, value, buckets.get(hash)));
        }
        return value;
    }

    public synchronized void remove(K key) {
        drain();
        var entry = find(Objects.requireNonNull(key));
        if (entry != null) unlink(entry);
    }

    private @Nullable Entry<K, V> find(K key) {
        for (var entry = buckets.get(System.identityHashCode(key)); entry != null; entry = entry.next) {
            if (entry.get() == key) return entry;
        }
        return null;
    }

    private void drain() {
        for (var reference = collected.poll(); reference != null; reference = collected.poll()) {
            @SuppressWarnings("unchecked") var entry = (Entry<K, V>) reference;
            unlink(entry);
        }
    }

    private void unlink(Entry<K, V> removed) {
        Entry<K, V> previous = null;
        for (var entry = buckets.get(removed.hash); entry != null; entry = entry.next) {
            if (entry == removed) {
                if (previous != null) previous.next = entry.next;
                else if (entry.next == null) buckets.remove(removed.hash);
                else buckets.put(removed.hash, entry.next);
                return;
            }
            previous = entry;
        }
    }

    private static final class Entry<K, V> extends WeakReference<K> {
        private final int hash;
        private final V value;
        private @Nullable Entry<K, V> next;

        private Entry(K key, ReferenceQueue<K> queue, int hash, V value, @Nullable Entry<K, V> next) {
            super(key, queue);
            this.hash = hash;
            this.value = value;
            this.next = next;
        }
    }
}
