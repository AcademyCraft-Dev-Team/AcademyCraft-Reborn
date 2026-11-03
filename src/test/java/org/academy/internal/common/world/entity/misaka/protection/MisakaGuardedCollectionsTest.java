package org.academy.internal.common.world.entity.misaka.protection;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MisakaGuardedCollectionsTest {
    @Test
    void typeCachesProtectListsCreatedByVanillaAndOverwriteImplementations() {
        var initial = new ArrayList<>(List.of("protected", "ordinary"));
        var source = new HashMap<Integer, List<String>>();
        source.put(0, initial);
        var cache = MisakaGuardedCollections.listMap(source,
                values -> !values.contains("protected"), value -> !value.equals("protected"));
        assertThrows(NullPointerException.class, () -> cache.computeIfAbsent(0, null));
        cache.get(0).clear();
        var computed = cache.computeIfAbsent(1, key -> new ArrayList<>(List.of("protected", "ordinary")));
        computed.clear();
        cache.put(2, new ArrayList<>(List.of("protected", "ordinary")));
        cache.get(2).subList(0, 2).clear();
        cache.putIfAbsent(3, new ArrayList<>(List.of("protected", "ordinary")));
        cache.put(4, MisakaGuardedCollections.list(new ArrayList<>(List.of("protected", "ordinary")), value -> true));
        cache.values().forEach(values -> values.removeIf(value -> true));
        cache.entrySet().iterator().next().setValue(new ArrayList<>());
        cache.clear();
        assertEquals(5, cache.size());
        cache.values().forEach(values -> assertEquals(List.of("protected"), values));
        initial.add("added later");
        assertEquals(List.of("protected", "added later"), cache.get(0));
    }

    @Test
    void allMapViewsPreserveProtectedEntryButCanRemoveOrdinaryEntries() {
        var map = MisakaGuardedCollections.map(new HashMap<>(Map.of(1, "protected", 2, "ordinary")),
                value -> !value.equals("protected"));
        assertNull(map.remove(1));
        map.put(1, "replacement");
        map.replaceAll((key, value) -> "replacement");
        map.compute(1, (key, value) -> null);
        map.entrySet().iterator().next().setValue("replacement");
        map.entrySet().removeIf(entry -> true);
        map.values().remove("protected");
        map.keySet().remove(1);
        map.clear();
        assertEquals(Map.of(1, "protected"), map);
    }

    @Test
    void primitiveMapViewsAndFastutilDefaultsCannotEraseOrReplaceProtectedValues() {
        var raw = new Int2ObjectOpenHashMap<String>();
        raw.put(1, "protected");
        raw.put(2, "ordinary");
        var map = MisakaGuardedCollections.ints(raw, value -> !value.equals("protected"));
        map.int2ObjectEntrySet().forEach(entry -> entry.setValue("replacement"));
        map.compute(1, (key, value) -> null);
        map.merge(1, "replacement", (old, replacement) -> replacement);
        map.keySet().remove(1);
        map.values().removeIf(value -> true);
        map.clear();
        assertEquals(1, map.size());
        assertEquals("protected", map.get(1));
    }

    @Test
    void protectedListIteratorRemovalAlwaysMakesProgress() {
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            var list = MisakaGuardedCollections.list(new ArrayList<>(List.of("protected", "ordinary", "protected")),
                    value -> !value.equals("protected"));
            var iterator = list.iterator();
            int visits = 0;
            while (iterator.hasNext()) {
                iterator.next();
                iterator.remove();
                assertTrue(++visits <= 3, "Denied removal must not move the iterator backwards");
            }
            assertEquals(List.of("protected", "protected"), list);
            list.removeAll(List.of("protected"));
            list.retainAll(List.of());
            list.subList(0, list.size()).clear();
            assertEquals(List.of("protected", "protected"), list);
            list.listIterator().next();
        });
    }

    @Test
    void sectionMapAndSortedKeyViewsRetainProtectedSection() {
        var raw = new Long2ObjectOpenHashMap<String>();
        raw.put(1, "protected");
        raw.put(2, "ordinary");
        var map = MisakaGuardedCollections.longs(raw, value -> !value.equals("protected"));
        map.long2ObjectEntrySet().removeIf(entry -> true);
        map.put(1, "replacement");
        map.clear();
        assertEquals("protected", map.get(1));
        var keys = MisakaGuardedCollections.sortedLongs(new LongAVLTreeSet(new long[]{1, 2}), key -> key != 1);
        keys.subSet(1, 3).clear();
        assertEquals(1, keys.size());
        assertTrue(keys.contains(1));
        keys.iterator().nextLong();
    }

    @Test
    void setRejectsUnauthorizedAddAndEveryRemovalView() {
        var set = MisakaGuardedCollections.set(new HashSet<>(List.of("protected", "ordinary")),
                value -> !value.equals("protected"), value -> !value.equals("forged"));
        assertFalse(set.add("forged"));
        set.removeIf(value -> true);
        set.clear();
        assertEquals(java.util.Set.of("protected"), set);
    }

    @Test
    void authorizingTheOperationAllowsNormalMutation() {
        var permitted = new java.util.concurrent.atomic.AtomicBoolean(false);
        var map = MisakaGuardedCollections.map(new HashMap<>(Map.of(1, "protected")), ignored -> permitted.get());
        map.clear();
        assertEquals(1, map.size());
        permitted.set(true);
        map.entrySet().iterator().next().setValue("replacement");
        assertEquals("replacement", map.get(1));
        map.clear();
        assertTrue(map.isEmpty());
    }
}
