package org.academy.internal.common.world.entity.misaka.protection;

import java.util.Set;
import java.util.Objects;
import java.util.NoSuchElementException;
import java.util.Map;
import java.util.ListIterator;
import java.util.List;
import java.util.Iterator;
import java.util.ArrayList;
import java.util.AbstractSet;
import java.util.AbstractMap;
import java.util.AbstractList;
import it.unimi.dsi.fastutil.longs.LongBidirectionalIterator;
import it.unimi.dsi.fastutil.longs.LongComparator;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import it.unimi.dsi.fastutil.longs.AbstractLongSortedSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.AbstractLong2ObjectMap;
import it.unimi.dsi.fastutil.ints.AbstractInt2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.longs.*;
import it.unimi.dsi.fastutil.objects.AbstractObjectSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import net.minecraft.world.level.entity.EntitySection;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Function;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

public final class MisakaGuardedCollections {
    private MisakaGuardedCollections() {
    }

    public static <T> Predicate<T> membership(MisakaLifecycleGuard.IndexOperation operation) {
        return value -> MisakaLifecycleGuard.allowIndexMutation(value, operation);
    }

    public static boolean mayRemoveContents(Iterable<?> values) {
        for (var value : values) {
            if (!MisakaLifecycleGuard.allowIndexMutation(value, MisakaLifecycleGuard.IndexOperation.SECTION))
                return false;
        }
        return true;
    }

    public static boolean mayRemoveSection(EntitySection<?> section) {
        return section.getEntities().allMatch(membership(MisakaLifecycleGuard.IndexOperation.SECTION));
    }

    public static LongPredicate sectionKeys(Long2ObjectMap<? extends @Nullable EntitySection<?>> sections) {
        return key -> {
            var section = sections.get(key);
            return section == null || mayRemoveSection(section);
        };
    }

    public static boolean mayRemoveTracker(Object tracker) {
        return !(tracker instanceof MisakaTrackedEntityState state)
                || MisakaLifecycleGuard.allowIndexMutation(state.academy$trackedEntity(), MisakaLifecycleGuard.IndexOperation.TRACKING);
    }

    public static <K extends @Nullable Object, V> Map<K, V> map(Map<K, V> source, Predicate<? super V> mayRemove) {
        return new GuardedMap<>(source, mayRemove);
    }

    public static <K, V> Map<K, List<V>> listMap(Map<K, List<V>> source,
                                                 Predicate<? super List<V>> mayRemove,
                                                 Predicate<? super V> mayRemoveElement) {
        UnaryOperator<List<V>> protect = values -> values == null
                || values instanceof GuardedList<?> guarded && guarded.mayRemove == mayRemoveElement
                ? values : list(values, mayRemoveElement);
        source.replaceAll((key, values) -> protect.apply(values));
        return new GuardedMap<>(source, mayRemove, protect);
    }

    public static <V> Int2ObjectMap<V> ints(Int2ObjectMap<V> source, Predicate<? super V> mayRemove) {
        return new GuardedInts<>(source, mayRemove, false);
    }

    public static <V> Int2ObjectMap<V> trackedEntities(Int2ObjectMap<V> source) {
        return intsWithCachedKeys(source, MisakaGuardedCollections::mayRemoveTracker);
    }

    static <V> Int2ObjectMap<V> intsWithCachedKeys(Int2ObjectMap<V> source, Predicate<? super V> mayRemove) {
        return new GuardedInts<>(source, mayRemove, true);
    }

    public static <V> Long2ObjectMap<V> longs(Long2ObjectMap<V> source, Predicate<? super V> mayRemove) {
        return new GuardedLongs<>(source, mayRemove);
    }

    public static LongSortedSet sortedLongs(LongSortedSet source, LongPredicate mayRemove) {
        return new GuardedLongSet(source, mayRemove);
    }

    public static <V> List<V> list(List<V> source, Predicate<? super V> mayRemove) {
        return new GuardedList<>(source, mayRemove);
    }

    public static <V> Set<V> set(Set<V> source, Predicate<? super V> mayRemove) {
        return new GuardedSet<>(source, mayRemove, ignored -> true);
    }

    public static <V> Set<V> set(Set<V> source, Predicate<? super V> mayRemove, Predicate<? super V> mayAdd) {
        return new GuardedSet<>(source, mayRemove, mayAdd);
    }

    private static final class GuardedMap<K extends @Nullable Object, V extends @Nullable Object> extends AbstractMap<K, V> {
        private final Map<K, V> source;
        private final Predicate<? super V> mayRemove;
        private final UnaryOperator<V> protectValue;

        private GuardedMap(Map<K, V> source, Predicate<? super V> mayRemove) {
            this(source, mayRemove, UnaryOperator.identity());
        }

        private GuardedMap(Map<K, V> source, Predicate<? super V> mayRemove, UnaryOperator<V> protectValue) {
            this.source = source;
            this.mayRemove = mayRemove;
            this.protectValue = protectValue;
        }

        @Override
        public @Nullable V get(@Nullable Object key) {
            return source.get(key);
        }

        @Override
        public boolean containsKey(@Nullable Object key) {
            return source.containsKey(key);
        }

        @Override
        public int size() {
            return source.size();
        }

        @Override
        public @Nullable V put(K key, V value) {
            V old = source.get(key);
            return old != null && old != value && !mayRemove.test(old) ? old : source.put(key, protectValue.apply(value));
        }

        @Override
        public @Nullable V computeIfAbsent(K key, Function<? super K, ? extends V> factory) {
            Objects.requireNonNull(factory);
            V value = get(key);
            if (value == null) {
                V created = factory.apply(key);
                if (created != null) {
                    put(key, created);
                    value = get(key);
                }
            }
            return value;
        }

        @Override
        public @Nullable V remove(@Nullable Object key) {
            V old = source.get(key);
            return old != null && !mayRemove.test(old) ? null : source.remove(key);
        }

        @Override
        public void clear() {
            for (var key : new ArrayList<>(source.keySet())) remove(key);
        }

        @Override
        public Set<Entry<K, V>> entrySet() {
            return new AbstractSet<>() {
                @Override
                public int size() {
                    return source.size();
                }

                @Override
                public void clear() {
                    GuardedMap.this.clear();
                }

                @Override
                public Iterator<Entry<K, V>> iterator() {
                    var keys = new ArrayList<>(source.keySet());
                    return new Iterator<>() {
                        private int cursor;
                        private int current = -1;

                        @Override
                        public boolean hasNext() {

                            while (cursor < keys.size() && !source.containsKey(keys.get(cursor))) cursor++;
                            return cursor < keys.size();
                        }

                        @Override
                        public Entry<K, V> next() {
                            if (!hasNext()) throw new NoSuchElementException();
                            current = cursor++;
                            K key = keys.get(current);
                            return new SimpleEntry<>(key, source.get(key)) {
                                @Override
                                public @Nullable V setValue(V value) {
                                    V old = GuardedMap.this.put(key, value);
                                    super.setValue(source.get(key));
                                    return old;
                                }
                            };
                        }

                        @Override
                        public void remove() {
                            if (current < 0) throw new IllegalStateException();
                            GuardedMap.this.remove(keys.get(current));
                            current = -1;
                        }
                    };
                }
            };
        }
    }

    private static final class GuardedInts<V extends @Nullable Object> extends AbstractInt2ObjectMap<V> {
        private final Int2ObjectMap<V> source;
        private final Predicate<? super V> mayRemove;
        private final boolean cacheKeys;
        private int @Nullable [] cachedKeys;

        private GuardedInts(Int2ObjectMap<V> source, Predicate<? super V> mayRemove, boolean cacheKeys) {
            this.source = source;
            this.mayRemove = mayRemove;
            this.cacheKeys = cacheKeys;
            defaultReturnValue(source.defaultReturnValue());
        }

        @Override
        public @Nullable V get(int key) {
            return source.get(key);
        }

        @Override
        public boolean containsKey(int key) {
            return source.containsKey(key);
        }

        @Override
        public int size() {
            return source.size();
        }

        @Override
        public @Nullable V put(int key, V value) {
            V old = source.get(key);
            if (old != null && old != value && !mayRemove.test(old)) return old;
            int size = source.size();
            V previous = source.put(key, value);
            if (source.size() != size) cachedKeys = null;
            return previous;
        }

        @Override
        public @Nullable V remove(int key) {
            V old = source.get(key);
            if (old != null && !mayRemove.test(old)) return defaultReturnValue();
            int size = source.size();
            V previous = source.remove(key);
            if (source.size() != size) cachedKeys = null;
            return previous;
        }

        @Override
        public void clear() {
            for (int key : snapshotKeys()) remove(key);
        }

        private int[] snapshotKeys() {
            if (!cacheKeys) return source.keySet().toIntArray();
            if (cachedKeys == null) cachedKeys = source.keySet().toIntArray();
            return cachedKeys;
        }

        @Override
        public ObjectSet<Entry<V>> int2ObjectEntrySet() {
            return new AbstractObjectSet<>() {
                @Override
                public int size() {
                    return source.size();
                }

                @Override
                public void clear() {
                    GuardedInts.this.clear();
                }

                @Override
                public ObjectIterator<Entry<V>> iterator() {
                    int[] keys = snapshotKeys();
                    return new ObjectIterator<>() {
                        private int cursor;
                        private int current;
                        private boolean removable;

                        @Override
                        public boolean hasNext() {
                            while (cursor < keys.length && !source.containsKey(keys[cursor])) cursor++;
                            return cursor < keys.length;
                        }

                        @Override
                        public Entry<V> next() {
                            if (!hasNext()) throw new NoSuchElementException();
                            current = keys[cursor++];
                            removable = true;
                            int key = current;
                            return new BasicEntry<>(key, source.get(key)) {
                                @Override
                                public @Nullable V setValue(V replacement) {
                                    V old = GuardedInts.this.put(key, replacement);
                                    this.value = source.get(key);
                                    return old;
                                }
                            };
                        }

                        @Override
                        public void remove() {
                            if (!removable) throw new IllegalStateException();
                            GuardedInts.this.remove(current);
                            removable = false;
                        }
                    };
                }
            };
        }
    }

    private static final class GuardedList<V> extends AbstractList<V> {
        private final List<V> source;
        private final Predicate<? super V> mayRemove;

        private GuardedList(List<V> source, Predicate<? super V> mayRemove) {
            this.source = source;
            this.mayRemove = mayRemove;
        }

        @Override
        public V get(int index) {
            return source.get(index);
        }

        @Override
        public int size() {
            return source.size();
        }

        @Override
        public void add(int index, V value) {
            source.add(index, value);
        }

        @Override
        public V set(int index, V value) {
            V old = source.get(index);
            return old != value && !mayRemove.test(old) ? old : source.set(index, value);
        }

        @Override
        public V remove(int index) {
            V old = source.get(index);
            return mayRemove.test(old) ? source.remove(index) : old;
        }

        @Override
        public boolean remove(@Nullable Object value) {
            int index = source.indexOf(value);
            return index >= 0 && mayRemove.test(source.get(index)) && source.remove(value);
        }

        @Override
        public void clear() {
            for (int index = source.size() - 1; index >= 0; index--) remove(index);
        }

        @Override
        public boolean removeIf(Predicate<? super V> filter) {
            boolean changed = false;
            for (int index = source.size() - 1; index >= 0; index--) {
                V value = source.get(index);
                if (filter.test(value) && mayRemove.test(value)) {
                    source.remove(index);
                    changed = true;
                }
            }
            return changed;
        }

        @Override
        public Iterator<V> iterator() {
            return listIterator(0);
        }

        @Override
        public ListIterator<V> listIterator(int start) {
            var snapshot = new ArrayList<>(source);
            var iterator = snapshot.listIterator(start);
            return new ListIterator<>() {
                private @Nullable V current;
                private boolean editable;

                @Override
                public boolean hasNext() {
                    return iterator.hasNext();
                }

                @Override
                public V next() {
                    current = iterator.next();
                    editable = true;
                    return current;
                }

                @Override
                public boolean hasPrevious() {
                    return iterator.hasPrevious();
                }

                @Override
                public V previous() {
                    current = iterator.previous();
                    editable = true;
                    return current;
                }

                @Override
                public int nextIndex() {
                    return iterator.nextIndex();
                }

                @Override
                public int previousIndex() {
                    return iterator.previousIndex();
                }

                @Override
                public void remove() {
                    if (!editable) throw new IllegalStateException();
                    GuardedList.this.remove(current);
                    iterator.remove();
                    editable = false;
                }

                @Override
                public void set(V value) {
                    if (!editable) throw new IllegalStateException();
                    int index = source.indexOf(current);
                    if (index >= 0) GuardedList.this.set(index, value);
                    if (index >= 0 && source.get(index) == value) {
                        iterator.set(value);
                        current = value;
                    }
                }

                @Override
                public void add(V value) {
                    GuardedList.this.add(Math.min(iterator.nextIndex(), source.size()), value);
                    iterator.add(value);
                    editable = false;
                }
            };
        }
    }

    private static final class GuardedLongs<V extends @Nullable Object> extends AbstractLong2ObjectMap<V> {
        private final Long2ObjectMap<V> source;
        private final Predicate<? super V> mayRemove;

        private GuardedLongs(Long2ObjectMap<V> source, Predicate<? super V> mayRemove) {
            this.source = source;
            this.mayRemove = mayRemove;
            defaultReturnValue(source.defaultReturnValue());
        }

        @Override
        public @Nullable V get(long key) {
            return source.get(key);
        }

        @Override
        public boolean containsKey(long key) {
            return source.containsKey(key);
        }

        @Override
        public int size() {
            return source.size();
        }

        @Override
        public @Nullable V put(long key, V value) {
            V old = source.get(key);
            return old != null && old != value && !mayRemove.test(old) ? old : source.put(key, value);
        }

        @Override
        public @Nullable V remove(long key) {
            V old = source.get(key);
            return old != null && !mayRemove.test(old) ? defaultReturnValue() : source.remove(key);
        }

        @Override
        public void clear() {
            for (long key : source.keySet().toLongArray()) remove(key);
        }

        @Override
        public ObjectSet<Entry<V>> long2ObjectEntrySet() {
            return new AbstractObjectSet<>() {
                @Override
                public int size() {
                    return source.size();
                }

                @Override
                public void clear() {
                    GuardedLongs.this.clear();
                }

                @Override
                public ObjectIterator<Entry<V>> iterator() {
                    long[] keys = source.keySet().toLongArray();
                    return new ObjectIterator<>() {
                        private int cursor;
                        private long current;
                        private boolean removable;

                        @Override
                        public boolean hasNext() {
                            while (cursor < keys.length && !source.containsKey(keys[cursor])) cursor++;
                            return cursor < keys.length;
                        }

                        @Override
                        public Entry<V> next() {
                            if (!hasNext()) throw new NoSuchElementException();
                            current = keys[cursor++];
                            removable = true;
                            long key = current;
                            return new BasicEntry<>(key, source.get(key)) {
                                @Override
                                public @Nullable V setValue(V replacement) {
                                    V old = GuardedLongs.this.put(key, replacement);
                                    this.value = source.get(key);
                                    return old;
                                }
                            };
                        }

                        @Override
                        public void remove() {
                            if (!removable) throw new IllegalStateException();
                            GuardedLongs.this.remove(current);
                            removable = false;
                        }
                    };
                }
            };
        }
    }

    private static final class GuardedLongSet extends AbstractLongSortedSet {
        private final LongSortedSet source;
        private final LongPredicate mayRemove;

        private GuardedLongSet(LongSortedSet source, LongPredicate mayRemove) {
            this.source = source;
            this.mayRemove = mayRemove;
        }

        @Override
        public int size() {
            return source.size();
        }

        @Override
        public boolean contains(long value) {
            return source.contains(value);
        }

        @Override
        public boolean add(long value) {
            return source.add(value);
        }

        @Override
        public boolean remove(long value) {
            return mayRemove.test(value) && source.remove(value);
        }

        @Override
        public long firstLong() {
            return source.firstLong();
        }

        @Override
        public long lastLong() {
            return source.lastLong();
        }

        @Override
        public @Nullable LongComparator comparator() {
            return source.comparator();
        }

        @Override
        public LongSortedSet subSet(long from, long to) {
            return new GuardedLongSet(source.subSet(from, to), mayRemove);
        }

        @Override
        public LongSortedSet headSet(long to) {
            return new GuardedLongSet(source.headSet(to), mayRemove);
        }

        @Override
        public LongSortedSet tailSet(long from) {
            return new GuardedLongSet(source.tailSet(from), mayRemove);
        }

        @Override
        public LongBidirectionalIterator iterator() {
            return snapshot(Long.MIN_VALUE, false);
        }

        @Override
        public LongBidirectionalIterator iterator(long from) {
            return snapshot(from, true);
        }

        private LongBidirectionalIterator snapshot(long from, boolean positioned) {
            long[] values = source.toLongArray();
            int start = 0;
            if (positioned) while (start < values.length && values[start] <= from) start++;
            final int initial = start;
            return new LongBidirectionalIterator() {
                private int cursor = initial;
                private long current;
                private boolean removable;

                @Override
                public boolean hasNext() {
                    return cursor < values.length;
                }

                @Override
                public boolean hasPrevious() {
                    return cursor > 0;
                }

                @Override
                public long nextLong() {
                    if (!hasNext()) throw new NoSuchElementException();
                    current = values[cursor++];
                    removable = true;
                    return current;
                }

                @Override
                public long previousLong() {
                    if (!hasPrevious()) throw new NoSuchElementException();
                    current = values[--cursor];
                    removable = true;
                    return current;
                }

                @Override
                public void remove() {
                    if (!removable) throw new IllegalStateException();
                    GuardedLongSet.this.remove(current);
                    removable = false;
                }
            };
        }
    }

    private static final class GuardedSet<V> extends AbstractSet<V> {
        private final Set<V> source;
        private final Predicate<? super V> mayRemove;
        private final Predicate<? super V> mayAdd;

        private GuardedSet(Set<V> source, Predicate<? super V> mayRemove, Predicate<? super V> mayAdd) {
            this.source = source;
            this.mayRemove = mayRemove;
            this.mayAdd = mayAdd;
        }

        @Override
        public int size() {
            return source.size();
        }

        @Override
        public boolean contains(Object value) {
            return source.contains(value);
        }

        @Override
        public boolean add(V value) {

            return !source.contains(value) && mayAdd.test(value) && source.add(value);
        }

        @Override
        public Iterator<V> iterator() {
            var values = new ArrayList<>(source);
            return new Iterator<>() {
                private int cursor;
                private int current = -1;

                @Override
                public boolean hasNext() {
                    return cursor < values.size();
                }

                @Override
                public V next() {
                    if (!hasNext()) throw new NoSuchElementException();
                    current = cursor++;
                    return values.get(current);
                }

                @Override
                public void remove() {
                    if (current < 0) throw new IllegalStateException();
                    var value = values.get(current);
                    if (mayRemove.test(value)) source.remove(value);
                    current = -1;
                }
            };
        }
    }
}
