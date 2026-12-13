package org.academy.internal.client.time;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ItemPickupParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.entity.Entity;
import org.academy.internal.client.time.TemporalReplayClient.Track;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;

/** Client-thread particle snapshots. A particle that leaves the field stays on the live timeline. */
public final class TemporalParticleHistory {
    private static final Frames<Particle, Sample> FRAMES = new Frames<>(65_536);
    private static @Nullable UUID session;
    private static long from, tick;
    private static @Nullable Map<Particle, Sample> selected;
    private static @Nullable UUID emitter;
    private static boolean restoring;

    private TemporalParticleHistory() {}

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
        if (source != null) {
            var entity = level.getEntity(source);
            if (entity != null) {
                if (TemporalReplayClient.immune(entity)) return null;
                var owner = TemporalReplayClient.track(entity);
                if (owner != null && !owner.spatial()) return owner;
            }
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
        if (!track.id().equals(session)) {
            FRAMES.clear();
            session = track.id();
            tick = track.tick();
            FRAMES.begin(tick, track.firstTick());
        }
        FRAMES.put(particle, access.academy$captureParticle());
    }

    public static void beginTick(ParticleEngine engine) {
        if (session == null) return;
        var track = TemporalReplayClient.get(session);
        if (track == null) return;
        if (!track.playing()) {
            tick = track.tick();
            FRAMES.begin(tick, track.firstTick());
            return;
        }
        if (selected != null && tick == track.tick()) return;
        from = tick;
        tick = track.tick();
        selected = FRAMES.at(tick);
        for (var sample : selected.entrySet()) {
            var particle = sample.getKey();
            var access = (Access) particle;
            if (access.academy$particleTrack() != track) continue;
            boolean live = particle.isAlive();
            access.academy$restoreParticle(sample.getValue(), live && from > tick);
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
        if (selected != null && !selected.containsKey(particle)) particle.remove();
        return true;
    }

    public static float phase(Track track, float partialTick) {
        return selected == null ? 1.0F : phase(from, tick, track.time(partialTick));
    }

    static float phase(long from, long to, double time) {
        return from <= to ? 1.0F : (float) Math.clamp((from - time) / (from - to), 0.0D, 1.0D);
    }

    public static void branch(UUID id, long targetTick) {
        if (!id.equals(session)) return;
        selected = null;
        tick = targetTick;
        FRAMES.branch(tick);
    }

    public static void forget(UUID id) {
        if (id.equals(session)) clear();
    }

    public static void clear() {
        session = null;
        selected = null;
        FRAMES.clear();
        emitter = null;
    }

    /** Keep empty ticks as lifetime boundaries; a network gap is not the same as an empty tick. */
    static final class Frames<K, V> {
        private final NavigableMap<Long, Map<K, V>> frames = new TreeMap<>();
        private final int limit;
        private Map<K, V> current = Map.of();
        private int size;

        Frames(int limit) {
            this.limit = limit;
        }

        void begin(long tick, long firstTick) {
            while (!frames.isEmpty() && frames.firstKey() < firstTick) size -= frames.pollFirstEntry().getValue().size();
            current = new IdentityHashMap<>();
            var old = frames.put(tick, current);
            if (old != null) size -= old.size();
        }

        void put(K subject, V value) {
            if (current.size() >= limit && !current.containsKey(subject)) return;
            if (current.put(subject, value) == null) size++;
            while (size > limit) size -= frames.pollFirstEntry().getValue().size();
        }

        Map<K, V> at(long tick) {
            var frame = frames.floorEntry(tick);
            return frame == null ? Map.of() : frame.getValue();
        }

        void branch(long tick) {
            while (!frames.isEmpty() && frames.lastKey() > tick) size -= frames.pollLastEntry().getValue().size();
            current = Map.of();
        }

        void clear() {
            current = Map.of();
            frames.clear();
            size = 0;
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
