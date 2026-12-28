package org.academy.internal.server.entity;

import org.jspecify.annotations.Nullable;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

final class WeakIdentitySet<T> {
    private final ConcurrentHashMap<Integer, Entry<T>> buckets = new ConcurrentHashMap<>();
    private final ReferenceQueue<T> collected = new ReferenceQueue<>();

    boolean contains(T value) {
        if (buckets.isEmpty()) return false;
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
                        var next = entry.next;
                        if (next == null) buckets.remove(removed.hash);
                        else buckets.put(removed.hash, next);
                    } else previous.next = entry.next;
                    break;
                }
                previous = entry;
            }
        }
    }

    synchronized void removeIf(Predicate<T> predicate) {
        drain();
        var iterator = buckets.entrySet().iterator();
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
        private volatile @Nullable Entry<T> next;

        private Entry(T value, ReferenceQueue<T> queue, int hash, @Nullable Entry<T> next) {
            super(value, queue);
            this.hash = hash;
            this.next = next;
        }
    }
}
