package org.academy.internal.server.time;

import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalReplayAdapter;
import org.academy.internal.common.authority.CallerAuthority;
import org.jspecify.annotations.Nullable;

import java.util.*;

/** Server-local, opt-in state channels. A recording never rebinds bytes to a new registration. */
final class TemporalReplayAdapters {
    private static final int MAX_FRAME_BYTES = 32 * 1024;
    private final MinecraftServer server;
    private final Map<Identifier, Entry> registrations = new LinkedHashMap<>();
    private boolean calling;

    TemporalReplayAdapters(MinecraftServer server) {
        this.server = server;
    }

    void requireIdle() {
        if (calling) throw new IllegalStateException("Cannot change timelines from a replay adapter");
    }

    TemporalReplayAdapter.Registration register(Identifier id, EntityType<?> type, TemporalReplayAdapter adapter,
                                                CallerAuthority.Origin owner) {
        requireIdle();
        Objects.requireNonNull(id);
        Objects.requireNonNull(type);
        Objects.requireNonNull(adapter);
        if (registrations.containsKey(id)) throw new IllegalArgumentException("Duplicate replay adapter " + id);
        if (registrations.size() >= 64 || registrations.values().stream().filter(e -> e.type == type).count() >= 4) {
            throw new IllegalStateException("Too many replay adapters");
        }
        var entry = new Entry(id, type, adapter, owner);
        registrations.put(id, entry);
        return entry;
    }

    @Nullable Recording open() {
        return registrations.isEmpty() ? null : new Recording();
    }

    void clear() {
        for (var entry : registrations.values()) entry.adapter = null;
        registrations.clear();
    }

    private final class Entry implements TemporalReplayAdapter.Registration {
        final Identifier id;
        final EntityType<?> type;
        final CallerAuthority.Origin owner;
        @Nullable TemporalReplayAdapter adapter;

        Entry(Identifier id, EntityType<?> type, TemporalReplayAdapter adapter, CallerAuthority.Origin owner) {
            this.id = id;
            this.type = type;
            this.adapter = adapter;
            this.owner = owner;
        }

        @Override public void close() {
            if (!server.isSameThread()) throw new IllegalStateException("Replay adapter access off the server thread");
            requireIdle();
            if (adapter == null) return;
            if (!CallerAuthority.sameOwner(CallerAuthority.after(Entry.class, "close"), owner)) {
                throw new SecurityException("Replay adapter is owned by another mod");
            }
            adapter = null;
            registrations.remove(id, this);
        }
    }

    static final class Frame {
        private final byte[][] values;

        private Frame(byte[][] values) { this.values = values; }
    }

    final class Recording {
        private final Map<EntityType<?>, List<Entry>> byType = new IdentityHashMap<>();
        private final Set<Entry> disabled = new HashSet<>();
        private final Map<Entry, Set<UUID>> blocked = new HashMap<>();
        private int remaining;
        private int skipped;

        private Recording() {
            for (var entry : registrations.values()) {
                byType.computeIfAbsent(entry.type, ignored -> new ArrayList<>()).add(entry);
            }
        }

        int skipped() { return skipped; }
        void beginFrame() { remaining = MAX_FRAME_BYTES; }
        void resume() { blocked.clear(); }

        @Nullable Frame capture(Entity entity, @Nullable Frame previous) {
            var entries = byType.get(entity.getType());
            if (entries == null) return null;
            byte[][] values = previous == null ? null : previous.values;
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.get(i);
                var value = read(entry, entity);
                if (value != null && value.length > remaining) {
                    disable(entry, new IllegalStateException("Replay adapter frame budget exceeded"));
                    value = null;
                }
                if (value != null) remaining -= value.length;
                if (Arrays.equals(value, values == null ? null : values[i])) continue;
                if (values == null) values = new byte[entries.size()][];
                else if (previous != null && previous.values == values) values = values.clone();
                values[i] = value == null ? null : value.clone();
            }
            if (values == null) return null;
            return previous != null && previous.values == values ? previous : new Frame(values);
        }

        void restore(Entity entity, @Nullable Frame later, @Nullable Frame earlier) {
            if (later == earlier) return;
            var entries = byType.get(entity.getType());
            if (entries == null) return;
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.get(i);
                var target = earlier == null ? null : earlier.values[i];
                var expected = later == null ? null : later.values[i];
                var adapter = entry.adapter;
                if (adapter == null || disabled.contains(entry)
                        || Arrays.equals(expected, target) || blocked.getOrDefault(entry, Set.of()).contains(entity.getUUID())) {
                    continue;
                }
                // A gap breaks continuity even when an older value happens to match again.
                if (target != null && expected != null && Arrays.equals(read(entry, entity), expected)
                        && apply(entry, adapter, entity, target)) continue;
                if (!disabled.contains(entry) && blocked.computeIfAbsent(entry, ignored -> new HashSet<>())
                        .add(entity.getUUID())) skipped++;
            }
        }

        private byte @Nullable [] read(Entry entry, Entity entity) {
            if (entry.adapter == null || disabled.contains(entry)) return null;
            calling = true;
            try {
                var value = entry.adapter.capture(entity);
                if (value != null && value.length > TemporalReplayAdapter.MAX_SAMPLE_BYTES) {
                    throw new IllegalArgumentException("Replay adapter sample exceeds 4096 bytes");
                }
                return value;
            } catch (RuntimeException | LinkageError error) {
                disable(entry, error);
                return null;
            } finally {
                calling = false;
            }
        }

        private boolean apply(Entry entry, TemporalReplayAdapter adapter, Entity entity, byte[] target) {
            calling = true;
            try {
                return adapter.restore(entity, target.clone());
            } catch (RuntimeException | LinkageError error) {
                disable(entry, error);
                return false;
            } finally {
                calling = false;
            }
        }

        private void disable(Entry entry, Throwable failure) {
            if (!disabled.add(entry)) return;
            skipped++;
            AcademyCraft.LOGGER.warn("Disabled temporal adapter {} for this recording", entry.id, failure);
        }
    }
}
