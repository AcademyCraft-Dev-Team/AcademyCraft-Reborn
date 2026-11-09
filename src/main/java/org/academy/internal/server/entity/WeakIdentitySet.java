package org.academy.internal.server.entity;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.function.Predicate;

/** Weak instance membership with allocation-free reads, independent of mutable entity IDs. */
final class WeakIdentitySet<T> {
    private final Int2ObjectOpenHashMap<Entry<T>> buckets = new Int2ObjectOpenHashMap<>();
    private final ReferenceQueue<T> collected = new ReferenceQueue<>();

    synchronized boolean contains(T value) {
        for (var entry = buckets.get(System.identityHashCode(value)); entry != null; entry = entry.next) {
            if (entry.get() == value) return true;
        }
        return false;
    }

    synchronized void add(T value) {
        drain();
        if (contains(value)) return;
        int hash = System.identityHashCode(value);
        buckets.put(hash, new Entry<>(value, collected, hash, buckets.get(hash)));
    }

    synchronized void drain() {
        for (var reference = collected.poll(); reference != null; reference = collected.poll()) {
            @SuppressWarnings("unchecked") var removed = (Entry<T>) reference;
            Entry<T> previous = null;
            for (var entry = buckets.get(removed.hash); entry != null; entry = entry.next) {
                if (entry == removed) {
                    if (previous == null) {
                        if (entry.next == null) buckets.remove(removed.hash);
                        else buckets.put(removed.hash, entry.next);
                    } else previous.next = entry.next;
                    break;
                }
                previous = entry;
            }
        }
    }

    synchronized void removeIf(Predicate<T> predicate) {
        drain();
        var iterator = buckets.int2ObjectEntrySet().iterator();
        while (iterator.hasNext()) {
            var bucket = iterator.next();
            Entry<T> head = bucket.getValue();
            Entry<T> previous = null;
            for (var entry = head; entry != null; entry = entry.next) {
                var value = entry.get();
                if (value == null || predicate.test(value)) {
                    if (previous == null) head = entry.next;
                    else previous.next = entry.next;
                } else previous = entry;
            }
            if (head == null) iterator.remove();
            else bucket.setValue(head);
        }
    }

    private static final class Entry<T> extends WeakReference<T> {
        private final int hash;
        private Entry<T> next;

        private Entry(T value, ReferenceQueue<T> queue, int hash, Entry<T> next) {
            super(value, queue);
            this.hash = hash;
            this.next = next;
        }
    }
}
