package org.academy.internal.server.entity;

import org.junit.jupiter.api.Test;

import java.lang.ref.Reference;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class WeakIdentitySetTest {
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void collidingBucketEntriesAreComparedByReferenceAndUnlinkedIndependently() throws Exception {
        var values = new WeakIdentitySet<Object>();
        var target = new Object();
        var other = new Object();
        values.add(target);
        var field = WeakIdentitySet.class.getDeclaredField("buckets");
        field.setAccessible(true);
        var buckets = (Map) field.get(values);
        int hash = System.identityHashCode(target);
        var head = (Reference<?>) buckets.get(hash);
        var queueField = WeakIdentitySet.class.getDeclaredField("collected");
        queueField.setAccessible(true);
        var constructor = head.getClass().getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        // Force a hash collision without a probabilistic search or a production test hook.
        var collision = (Reference<?>) constructor.newInstance(other, queueField.get(values), hash, head);
        buckets.put(hash, collision);
        assertTrue(values.contains(target));
        collision.clear();
        assertTrue(collision.enqueue());
        values.drain();
        assertTrue(values.contains(target));
        assertSame(head, buckets.get(hash));
        values.removeIf(value -> value == target);
        assertTrue(buckets.isEmpty());
    }

    @Test
    void membershipUsesInstanceIdentityDespiteMutableEquality() {
        var values = new WeakIdentitySet<MutableKey>();
        var first = new MutableKey();
        var other = new MutableKey();
        values.add(first);
        values.add(first);
        first.id++;
        assertTrue(values.contains(first));
        assertFalse(values.contains(other));
        values.add(other);
        values.removeIf(value -> value == first);
        assertFalse(values.contains(first));
        assertTrue(values.contains(other));
    }

    private static final class MutableKey {
        int id;
        @Override public int hashCode() { return id; }
        @Override public boolean equals(Object other) {
            return other instanceof MutableKey key && id == key.id;
        }
    }

    @Test
    void queuedReferencesAreRemovedWithoutCollectingOtherInstances() throws Exception {
        var values = new WeakIdentitySet<Object>();
        var first = new Object();
        var other = new Object();
        values.add(first);
        values.add(other);
        var field = WeakIdentitySet.class.getDeclaredField("buckets");
        field.setAccessible(true);
        var buckets = (Map<?, ?>) field.get(values);
        var reference = (Reference<?>) buckets.get(System.identityHashCode(first));
        reference.clear();
        assertTrue(reference.enqueue());
        values.drain();
        assertFalse(values.contains(first));
        assertTrue(values.contains(other));
        values.removeIf(value -> true);
        assertTrue(buckets.isEmpty());
    }

    @Test
    void readersSeePublishedMembershipWhileWriterLockIsHeld() throws Exception {
        var values = new WeakIdentitySet<Object>();
        var value = new Object();
        synchronized (values) {
            values.add(value);
            assertTrue(CompletableFuture.supplyAsync(() -> values.contains(value))
                    .get(2, java.util.concurrent.TimeUnit.SECONDS));
        }
        values.removeIf(candidate -> candidate == value);
        assertFalse(CompletableFuture.supplyAsync(() -> values.contains(value))
                .get(2, java.util.concurrent.TimeUnit.SECONDS));
    }
}
