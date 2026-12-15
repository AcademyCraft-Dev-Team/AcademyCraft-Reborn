package org.academy.internal.client.time;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ItemPickupParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.entity.Entity;
import org.academy.internal.client.time.TemporalReplayClient.Track;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** Client-thread particle snapshots. A particle that leaves the field stays on the live timeline. */
public final class TemporalParticleHistory {
    private static final Budget<Particle, Sample> BUDGET = new Budget<>(65_536);
    private static final Map<UUID, Playback> PLAYBACKS = new HashMap<>();
    private static @Nullable UUID emitter;
    private static boolean restoring;

    private TemporalParticleHistory() {}

    private static final class Playback {
        final Frames<Particle, Sample> frames = new Frames<>(BUDGET);
        long from, tick;
        @Nullable Map<Particle, Sample> selected;

        void begin(Track track) {
            tick = track.tick();
            frames.begin(tick, track.firstTick());
        }
    }

    public static void emit(Entity entity, Runnable action) {
        var previous = swapEmitter(entity.getUUID());
        try {
            action.run();
        } finally {
            swapEmitter(previous);
        }
    }

    public static @Nullable UUID swapEmitter(@Nullable UUID source) {
        var previous = emitter;
        emitter = source;
        return previous;
    }

    public static @Nullable Track track(ClientLevel level, @Nullable UUID source, double x, double y, double z) {
        if (!TemporalReplayClient.inLevel(level)) return null;
        if (source != null) {
            var entity = level.getEntity(source);
            if (entity != null && TemporalReplayClient.immune(entity)) return null;
            // An owned particle can outlive a WORLD subject awaiting resurrection.
            var owner = TemporalReplayClient.subject(source);
            if (owner != null && (entity == null || !entity.isPassenger() && !entity.isVehicle())) return owner;
        }
        return TemporalReplayClient.track(x, y, z);
    }

    public static boolean suppressSpawn(Particle particle) {
        if (restoring || !TemporalReplayClient.active() || particle instanceof ItemPickupParticle) return false;
        var access = (Access) particle;
        access.academy$emitter(emitter);
        var track = access.academy$particleTrack();
        return track != null && track.playing();
    }

    public static void record(Particle particle) {
        if (!TemporalReplayClient.active() || !particle.isAlive() || particle instanceof ItemPickupParticle) return;
        var access = (Access) particle;
        var track = access.academy$particleTrack();
        if (track == null || track.playing()) return;
        var playback = PLAYBACKS.get(track.id());
        if (playback == null) {
            playback = new Playback();
            PLAYBACKS.put(track.id(), playback);
            playback.begin(track);
        }
        playback.frames.put(particle, access.academy$captureParticle());
    }

    public static void beginTick(ParticleEngine engine) {
        for (var entry : PLAYBACKS.entrySet()) {
            var track = TemporalReplayClient.get(entry.getKey());
            if (track == null) continue;
            if (track.playing()) restore(engine, track, entry.getValue());
            else entry.getValue().begin(track);
        }
    }

    private static void restore(ParticleEngine engine, Track track, Playback playback) {
        if (playback.selected != null && playback.tick == track.tick()) return;
        playback.from = playback.tick;
        playback.tick = track.tick();
        playback.frames.hold();
        playback.selected = playback.frames.at(playback.tick);
        for (var sample : playback.selected.entrySet()) {
            var particle = sample.getKey();
            var access = (Access) particle;
            if (access.academy$particleTrack() != track) continue;
            boolean live = particle.isAlive();
            access.academy$restoreParticle(sample.getValue(), live && playback.from > playback.tick);
            if (!live) {
                // Re-enter via the normal queue, including the engine's particle limits.
                restoring = true;
                try {
                    engine.add(particle);
                } finally {
                    restoring = false;
                }
            }
        }
    }

    public static boolean hold(Particle particle) {
        var track = ((Access) particle).academy$particleTrack();
        if (track == null || !track.playing()) return false;
        var playback = PLAYBACKS.get(track.id());
        if (playback != null && playback.selected != null && !playback.selected.containsKey(particle)) particle.remove();
        return true;
    }

    public static float phase(Track track, float partialTick) {
        var playback = PLAYBACKS.get(track.id());
        return playback == null || playback.selected == null ? 1.0F
                : phase(playback.from, playback.tick, track.time(partialTick));
    }

    static float phase(long from, long to, double time) {
        return from <= to ? 1.0F : (float) Math.clamp((from - time) / (from - to), 0.0D, 1.0D);
    }

    public static void branch(UUID id, long targetTick) {
        var playback = PLAYBACKS.get(id);
        if (playback == null) return;
        playback.selected = null;
        playback.tick = targetTick;
        playback.frames.branch(targetTick);
    }

    public static void forget(UUID id) {
        var playback = PLAYBACKS.remove(id);
        if (playback != null) playback.frames.clear();
    }

    public static void clear() {
        for (var playback : PLAYBACKS.values()) playback.frames.clear();
        PLAYBACKS.clear();
        emitter = null;
    }

    /** Compare capture order, not unrelated timeline ticks. Never evict a cursor's active playback. */
    static final class Budget<K, V> {
        private final Set<Frames<K, V>> histories = new HashSet<>();
        private final int limit;
        private long sequence;
        private int size;

        Budget(int limit) {
            this.limit = limit;
        }

        boolean reserve() {
            while (size >= limit) {
                Frames<K, V> oldest = null;
                long sequence = Long.MAX_VALUE;
                for (var history : histories) {
                    if (history.current == null || history.frames.size() <= 1) continue;
                    long first = history.frames.firstEntry().getValue().sequence;
                    if (first < sequence) {
                        oldest = history;
                        sequence = first;
                    }
                }
                if (oldest == null) return false;
                size -= oldest.frames.pollFirstEntry().getValue().samples.size();
            }
            size++;
            return true;
        }
    }

    /** Keep empty ticks as lifetime boundaries; a network gap is not the same as an empty tick. */
    static final class Frames<K, V> {
        private record Frame<K, V>(long sequence, Map<K, V> samples) {}
        private final NavigableMap<Long, Frame<K, V>> frames = new TreeMap<>();
        private final Budget<K, V> budget;
        private @Nullable Map<K, V> current;

        Frames(int limit) {
            this(new Budget<>(limit));
        }

        Frames(Budget<K, V> budget) {
            this.budget = budget;
        }

        void begin(long tick, long firstTick) {
            budget.histories.add(this);
            while (!frames.isEmpty() && frames.firstKey() < firstTick) {
                budget.size -= frames.pollFirstEntry().getValue().samples.size();
            }
            current = new IdentityHashMap<>();
            var old = frames.put(tick, new Frame<>(++budget.sequence, current));
            if (old != null) budget.size -= old.samples.size();
        }

        void put(K subject, V value) {
            if (current == null || !current.containsKey(subject) && !budget.reserve()) return;
            current.put(subject, value);
        }

        void hold() {
            current = null;
        }

        Map<K, V> at(long tick) {
            var frame = frames.floorEntry(tick);
            return frame == null ? Map.of() : frame.getValue().samples;
        }

        void branch(long tick) {
            while (!frames.isEmpty() && frames.lastKey() > tick) {
                budget.size -= frames.pollLastEntry().getValue().samples.size();
            }
            current = null;
        }

        void clear() {
            branch(-1);
            budget.histories.remove(this);
        }
    }

    public record Sample(double x, double y, double z, double dx, double dy, double dz, int age, int lifetime,
                         boolean onGround, boolean stoppedByCollision, @Nullable Appearance appearance) {}

    public record Appearance(TextureAtlasSprite sprite, float red, float green, float blue, float alpha,
                             float roll, float size) {}

    public interface Access {
        @Nullable UUID academy$emitter();
        void academy$emitter(@Nullable UUID source);
        @Nullable Track academy$particleTrack();
        Sample academy$captureParticle();
        void academy$restoreParticle(Sample sample, boolean interpolate);
    }

    public interface QuadAccess {
        Appearance academy$captureAppearance();
        void academy$restoreAppearance(Appearance appearance, boolean interpolate);
    }
}
