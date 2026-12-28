package org.academy.internal.common.util;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import org.junit.jupiter.api.Test;

import java.lang.ref.Reference;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class WeakIdentityMapTest {
    @Test
    void registrationAndRemovalUseIdentityAndReuseTheStoredValue() {
        var map = new WeakIdentityMap<String, Object>();
        var first = new String("same");
        var second = new String("same");
        var value = new Object();
        assertNull(map.get(first));
        assertSame(value, map.computeIfAbsent(first, ignored -> value));
        assertSame(value, map.computeIfAbsent(first, ignored -> fail("Duplicate registration")));
        assertNull(map.get(second));
        map.computeIfAbsent(second, ignored -> second.length());
        map.remove(first);
        assertNull(map.get(first));
        assertEquals(4, map.get(second));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void queuedCollisionRemovesOnlyItsOwnEntryIncludingAfterReregistration() throws Exception {
        var map = new WeakIdentityMap<Object, String>();
        var key = new Object();
        map.computeIfAbsent(key, ignored -> "original");
        var field = WeakIdentityMap.class.getDeclaredField("buckets");
        field.setAccessible(true);
        var buckets = (Int2ObjectOpenHashMap) field.get(map);
        int hash = System.identityHashCode(key);
        var original = (Reference<?>) buckets.get(hash);
        var queue = WeakIdentityMap.class.getDeclaredField("collected");
        queue.setAccessible(true);
        var constructor = original.getClass().getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        var other = new Object();
        var collision = (Reference<?>) constructor.newInstance(other, queue.get(map), hash, "collision", original);
        buckets.put(hash, collision);
        assertEquals("original", map.get(key));
        original.clear();
        assertTrue(original.enqueue());
        assertNull(map.get(key));
        assertSame(collision, buckets.get(hash));
        map.computeIfAbsent(key, ignored -> "replacement");
        collision.clear();
        assertTrue(collision.enqueue());
        assertEquals("replacement", map.get(key));
        map.remove(key);
        assertTrue(buckets.isEmpty());
    }

    @Test
    void concurrentRegistrationPublishesOneValue() throws Exception {
        var map = new WeakIdentityMap<>();
        var key = new Object();
        try (var executor = Executors.newFixedThreadPool(4)) {
            var tasks = new ArrayList<Future<Object>>();
            for (int i = 0; i < 16; i++) tasks.add(executor.submit(() -> map.computeIfAbsent(key, ignored -> new Object())));
            var value = tasks.getFirst().get(5, TimeUnit.SECONDS);
            for (var task : tasks) assertSame(value, task.get(5, TimeUnit.SECONDS));
        }
    }
}
