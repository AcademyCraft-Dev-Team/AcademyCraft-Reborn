package org.academy.internal.common.world.entity.misaka.protection;

import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntSortedSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class MisakaGuardedCollectionsTest {
    static Stream<Arguments> guardedMaps() {
        var objects = new LinkedHashMap<Integer, String>();
        var ints = new Int2ObjectLinkedOpenHashMap<String>();
        var longs = new Long2ObjectLinkedOpenHashMap<String>();
        var values = List.of("first", "second", "third", "fourth", "fifth");
        for (int index = 0; index < values.size(); index++) {
            objects.put(index, values.get(index));
            ints.put(index, values.get(index));
            longs.put(index, values.get(index));
        }
        return Stream.of(
                Arguments.of(Named.of("objects", MisakaGuardedCollections.map(objects, value -> !"protected".equals(value))),
                        List.of(0, 1, 2, 3, 4)),
                Arguments.of(Named.of("ints", MisakaGuardedCollections.ints(ints, value -> !"protected".equals(value))),
                        List.of(0, 1, 2, 3, 4)),
                Arguments.of(Named.of("longs", MisakaGuardedCollections.longs(longs, value -> !"protected".equals(value))),
                        List.of(0L, 1L, 2L, 3L, 4L)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("guardedMaps")
    <K> void valuesIteratorSkipsRemovedSnapshotKeys(Map<K, String> map, List<K> keys) {
        var iterator = map.values().iterator();
        map.remove(keys.getFirst());
        assertTrue(iterator.hasNext());
        assertTrue(iterator.hasNext());
        assertEquals("second", iterator.next());
        map.remove(keys.get(2));
        map.remove(keys.get(3));
        assertTrue(iterator.hasNext());
        assertEquals("fifth", iterator.next());
        assertFalse(iterator.hasNext());
        assertThrows(NoSuchElementException.class, iterator::next);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("guardedMaps")
    <K> void nextRechecksSnapshotKeysRemovedAfterHasNext(Map<K, String> map, List<K> keys) {
        var iterator = map.values().iterator();
        assertEquals("first", iterator.next());
        assertTrue(iterator.hasNext());
        map.remove(keys.get(1));
        map.remove(keys.get(2));
        assertEquals("fourth", iterator.next());
        assertTrue(iterator.hasNext());
        map.remove(keys.get(4));
        assertThrows(NoSuchElementException.class, iterator::next);
        assertFalse(iterator.hasNext());
        assertFalse(iterator.hasNext());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("guardedMaps")
    <K> void clearingDuringIterationExhaustsEveryMapView(Map<K, String> map, List<K> keys) {
        var entries = map.entrySet().iterator();
        var values = map.values().iterator();
        var keyIterator = map.keySet().iterator();
        assertEquals(keys.getFirst(), entries.next().getKey());
        assertEquals("first", values.next());
        assertEquals(keys.getFirst(), keyIterator.next());
        map.clear();
        assertFalse(entries.hasNext());
        assertFalse(values.hasNext());
        assertFalse(keyIterator.hasNext());
        assertThrows(NoSuchElementException.class, entries::next);
        assertThrows(NoSuchElementException.class, values::next);
        assertThrows(NoSuchElementException.class, keyIterator::next);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("guardedMaps")
    <K> void lookaheadKeepsRemoveTargetingLastReturnedEntry(Map<K, String> map, List<K> keys) {
        var iterator = map.entrySet().iterator();
        assertThrows(IllegalStateException.class, iterator::remove);
        assertEquals(keys.get(0), iterator.next().getKey());
        map.remove(keys.get(1));
        map.remove(keys.get(2));
        assertTrue(iterator.hasNext());
        assertTrue(iterator.hasNext());
        iterator.remove();
        assertFalse(map.containsKey(keys.get(0)));
        assertTrue(map.containsKey(keys.get(3)));
        assertThrows(IllegalStateException.class, iterator::remove);
        assertEquals(keys.get(3), iterator.next().getKey());
        map.remove(keys.get(4));
        assertFalse(iterator.hasNext());
        assertThrows(NoSuchElementException.class, iterator::next);
        iterator.remove();
        assertTrue(map.isEmpty());
        assertThrows(IllegalStateException.class, iterator::remove);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("guardedMaps")
    <K> void iteratorMutationsCheckCurrentValuePermissions(Map<K, String> map, List<K> keys) {
        var iterator = map.entrySet().iterator();
        var protectedEntry = iterator.next();
        map.put(keys.getFirst(), "protected");
        assertEquals("protected", protectedEntry.setValue("replacement"));
        assertEquals("protected", protectedEntry.getValue());
        map.remove(keys.get(1));
        assertTrue(iterator.hasNext());
        iterator.remove();
        assertEquals("protected", map.get(keys.getFirst()));
        assertThrows(IllegalStateException.class, iterator::remove);
        var ordinaryEntry = iterator.next();
        assertEquals(keys.get(2), ordinaryEntry.getKey());
        assertEquals("third", ordinaryEntry.setValue("replacement"));
        assertEquals("replacement", map.get(keys.get(2)));
        iterator.remove();
        assertFalse(map.containsKey(keys.get(2)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("guardedMaps")
    <K> void presentNullValuesRemainVisibleInSnapshot(Map<K, String> map, List<K> keys) {
        var iterator = map.values().iterator();
        map.put(keys.get(0), null);
        map.put(keys.get(1), null);
        map.remove(keys.get(1));
        assertTrue(iterator.hasNext());
        assertNull(iterator.next());
        assertEquals("third", iterator.next());
    }

    @Test
    void objectMapSnapshotSupportsNullKeysAndIgnoresNewKeys() {
        var source = new LinkedHashMap<Integer, String>();
        source.put(null, "null key");
        source.put(1, "removed");
        source.put(2, "last");
        var map = MisakaGuardedCollections.map(source, value -> true);
        var iterator = map.entrySet().iterator();
        source.remove(1);
        source.put(3, "new");
        assertNull(iterator.next().getKey());
        iterator.remove();
        assertFalse(source.containsKey(null));
        assertEquals(2, iterator.next().getKey());
        assertFalse(iterator.hasNext());
        assertEquals("new", map.get(3));
    }

    @Test
    void primitiveSnapshotsDistinguishMissingKeysFromDefaultReturnValues() {
        var ints = new Int2ObjectLinkedOpenHashMap<String>();
        ints.defaultReturnValue("default");
        ints.put(0, "default");
        ints.put(1, "removed");
        var guardedInts = MisakaGuardedCollections.ints(ints, value -> true);
        var intIterator = guardedInts.values().iterator();
        ints.remove(1);
        assertEquals("default", intIterator.next());
        assertFalse(intIterator.hasNext());
        assertThrows(NoSuchElementException.class, intIterator::next);

        var longs = new Long2ObjectLinkedOpenHashMap<String>();
        longs.defaultReturnValue("default");
        longs.put(0, "default");
        longs.put(1, "removed");
        var guardedLongs = MisakaGuardedCollections.longs(longs, value -> true);
        var longIterator = guardedLongs.values().iterator();
        longs.remove(1);
        assertEquals("default", longIterator.next());
        assertFalse(longIterator.hasNext());
        assertThrows(NoSuchElementException.class, longIterator::next);
    }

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
    void trackerKeySnapshotsAreReusedUntilMembershipChanges() {
        class CountingMap extends Int2ObjectLinkedOpenHashMap<String> {
            int keyReads;

            @Override public @NonNull IntSortedSet keySet() {
                keyReads++;
                return super.keySet();
            }
        }
        var raw = new CountingMap();
        raw.put(1, "protected");
        raw.put(2, "old");
        var map = MisakaGuardedCollections.intsWithCachedKeys(raw, value -> !value.equals("protected"));
        var original = map.values().iterator();
        assertEquals(List.of("protected", "old"), new ArrayList<>(map.values()));
        map.put(2, "updated");
        map.remove(1);
        assertEquals(List.of("protected", "updated"), new ArrayList<>(map.values()));
        assertEquals(1, raw.keyReads);

        map.remove(2);
        map.put(3, "new");
        assertEquals(List.of("protected", "new"), new ArrayList<>(map.values()));
        assertEquals(2, raw.keyReads);
        assertEquals("protected", original.next());
        assertFalse(original.hasNext());
        map.values().remove("new");
        assertEquals(List.of("protected"), new ArrayList<>(map.values()));
        assertEquals(3, raw.keyReads);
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
            list.retainAll(List.<String>of());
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
        assertEquals(Set.of("protected"), set);
    }

    @Test
    void authorizingTheOperationAllowsNormalMutation() {
        var permitted = new AtomicBoolean(false);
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
