package org.academy.internal.client.time;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.vfx.VfxRenderData;
import org.academy.api.client.render.vfx.VfxSink;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.EffectBudget;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.client.render.vfx.LightningCoreData;
import org.academy.internal.client.render.vfx.LightningMeshData;
import org.academy.internal.client.render.vfx.LightningRenderData;
import org.academy.internal.client.render.vfx.TemporalGraphFrame;
import org.academy.internal.client.render.vfx.TubeMesh;
import org.academy.internal.client.time.TemporalReplayClient.Track;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The replay cursor selects draw inputs, never spawn packets, world entities or simulation callbacks. */
public final class TemporalEffectHistory {
    private static final History<TemporalGraphFrame> GRAPHS = new History<>(64L << 20, 4L << 20);
    private static final History<VfxRenderData> VISUALS = new History<>(8L << 20, 1L << 20);
    private static final List<Projection<?>> PROJECTED = new CopyOnWriteArrayList<>();
    private TemporalEffectHistory() {}

    public static void forget(UUID id) {
        GRAPHS.forget(id);
        VISUALS.forget(id);
        PROJECTED.forEach(channel -> channel.history.forget(id));
    }

    public static void branch(UUID id, long tick) {
        GRAPHS.branch(id, tick);
        VISUALS.branch(id, tick);
        PROJECTED.forEach(channel -> channel.history.branch(id, tick));
    }

    public static void clearGraphs() { GRAPHS.clear(); }
    public static void clearVisuals() {
        VISUALS.clear();
        PROJECTED.forEach(Projection::clear);
    }
    public static void beginGraphs() { GRAPHS.begin(); }
    public static void beginVisuals() {
        VISUALS.begin();
        for (var channel : PROJECTED) if (!channel.early) channel.beginFrame();
    }

    public static void captureGraph(Track track, @Nullable Entity subject, ActiveEffect effect, EffectBudget budget) {
        var frame = GRAPHS.recording(track.id(), track.tick(), track.firstTick());
        if (frame == null) return;
        var graph = effect.effect();
        if (graph.buffer().count() == 0 && (graph.arcBuffer() == null || graph.arcBuffer().count() == 0)
                && (graph.stripBuffer() == null || graph.stripBuffer().count() == 0)) return;
        GRAPHS.add(frame, subject, TemporalGraphFrame.estimatedBytes(graph),
                () -> TemporalGraphFrame.capture(effect, budget));
    }

    public static void replayGraphs(float partialTick, Consumer<TemporalGraphFrame> draw) {
        GRAPHS.replay(partialTick, draw);
    }

    public static void replayVisuals(float partialTick, VfxSink sink) {
        VISUALS.replay(partialTick, sink::push);
    }

    /** Opt in only draw records whose vertices are in world space and not reused on subsequent frames. */
    public static @Nullable VfxSink sink(VfxSink output, @Nullable Entity actor, Vec3 position) {
        if (!TemporalReplayClient.active()) return output;
        var track = actor == null ? TemporalReplayClient.track(position.x, position.y, position.z)
                : TemporalReplayClient.track(actor);
        if (track == null) return output;
        if (track.playing()) return null;
        var frame = VISUALS.recording(track.id(), track.tick(), track.firstTick());
        if (frame == null) return output;
        return new VfxSink() {
            @Override
            public <T extends VfxRenderData> void push(@NonNull T data) {
                output.push(data);
                if (data instanceof LightningMeshData lightning) {
                    // ArcTube publishes a new immutable mesh on its worker; never retain the mutable tube.
                    var mesh = lightning.tube().mesh();
                    long bytes = 256L + 4L * (mesh.positions().length + mesh.uvs().length + mesh.indices().length);
                    TubeMesh captured = () -> mesh;
                    VISUALS.add(frame, actor, bytes, () -> data instanceof LightningCoreData
                            ? new LightningCoreData(captured) : new LightningRenderData(captured));
                } else {
                    VISUALS.add(frame, actor, 320, () -> data);
                }
            }
        };
    }

    /** One static channel per procedural renderer, for inputs that must be reprojected with the current camera. */
    public static final class Projection<T> {
        final History<T> history;
        private final boolean early;

        public Projection(long limit, long frameLimit) {
            this(limit, frameLimit, false);
        }

        private Projection(long limit, long frameLimit, boolean early) {
            history = new History<>(limit, frameLimit);
            this.early = early;
            PROJECTED.add(this);
        }

        /** Early scene masks call beginFrame themselves, before VfxManager starts its own render pass. */
        public static <T> Projection<T> early(long limit, long frameLimit) {
            return new Projection<>(limit, frameLimit, true);
        }

        public void beginFrame() { history.begin(); }

        public boolean live(Vec3 center, long bytes, @Nullable SharedGeometry mesh, Supplier<T> capture) {
            return live(null, center, bytes, mesh, capture);
        }

        public boolean live(@Nullable Entity actor, Vec3 center, long bytes, @Nullable SharedGeometry mesh,
                            Supplier<T> capture) {
            var track = actor == null ? TemporalReplayClient.track(center.x, center.y, center.z)
                    : TemporalReplayClient.track(actor);
            if (track == null) return true;
            if (track.playing()) return false;
            var frame = history.recording(track.id(), track.tick(), track.firstTick());
            if (frame != null) history.add(frame, actor, bytes, mesh, capture);
            return true;
        }

        public void replay(float partialTick, Consumer<T> draw) { history.replay(partialTick, draw); }
        public void clear() { history.clear(); }
    }

    /** Charge an immutable mesh once even when many frames share it and only their ages change. */
    public static final class SharedGeometry {
        private final long bytes;
        private int references;

        public SharedGeometry(long bytes) { this.bytes = bytes; }
        private long cost() { return references == 0 ? bytes : 0; }
    }

    record Sample<T>(@Nullable UUID actor, T data, @Nullable SharedGeometry mesh) {
        boolean visible(Track track) {
            if (actor == null) return true;
            var level = Minecraft.getInstance().level;
            if (level == null) return false;
            var entity = level.getEntity(actor);
            if (entity == null || entity.isRemoved()) {
                var owner = TemporalReplayClient.subject(actor);
                return owner != null ? owner == track : track.spatial();
            }
            var current = TemporalReplayClient.track(entity);
            return current != null && current.id().equals(track.id());
        }
    }

    static final class Frame<T> {
        final long sequence;
        final List<Sample<T>> samples = new ArrayList<>();
        long bytes;

        Frame(long sequence) { this.sequence = sequence; }
    }

    /** Record the first rendered frame per tick. Empty frames explicitly mark a finished effect. */
    static final class History<T> {
        private final Map<UUID, NavigableMap<Long, Frame<T>>> tracks = new LinkedHashMap<>();
        private final long limit, frameLimit;
        private long sequence, retained;

        History(long limit, long frameLimit) {
            this.limit = limit;
            this.frameLimit = frameLimit;
        }

        void begin() {
            sequence++;
            for (var id : tracks.keySet()) {
                var track = TemporalReplayClient.get(id);
                if (track != null && !track.playing()) recording(id, track.tick(), track.firstTick());
            }
        }

        @Nullable Frame<T> recording(UUID id, long tick, long firstTick) {
            var frames = tracks.computeIfAbsent(id, ignored -> new TreeMap<>());
            firstTick = Math.max(firstTick, tick - TemporalTimeline.MAX_TICKS);
            while (!frames.isEmpty() && frames.firstKey() < firstTick) release(frames.pollFirstEntry().getValue());
            var frame = frames.computeIfAbsent(tick, ignored -> new Frame<>(sequence));
            return frame.sequence == sequence ? frame : null;
        }

        void add(Frame<T> frame, @Nullable Entity actor, long bytes, Supplier<T> capture) {
            add(frame, actor, bytes, null, capture);
        }

        void add(Frame<T> frame, @Nullable Entity actor, long bytes, @Nullable SharedGeometry mesh, Supplier<T> capture) {
            if (bytes <= 0 || bytes > limit || bytes > frameLimit - frame.bytes
                    || mesh != null && mesh.bytes > limit - bytes) return;
            while (retained + bytes + (mesh == null ? 0 : mesh.cost()) > limit) {
                NavigableMap<Long, Frame<T>> oldest = null;
                for (var entry : tracks.entrySet()) {
                    var track = TemporalReplayClient.get(entry.getKey());
                    if (track != null && track.playing()) continue;
                    var frames = entry.getValue();
                    if (!frames.isEmpty() && (oldest == null
                            || frames.firstEntry().getValue().sequence < oldest.firstEntry().getValue().sequence)) {
                        oldest = frames;
                    }
                }
                if (oldest == null || oldest.firstEntry().getValue().sequence == sequence) return;
                release(oldest.pollFirstEntry().getValue());
            }
            frame.samples.add(new Sample<>(actor == null ? null : actor.getUUID(), capture.get(), mesh));
            if (mesh != null && mesh.references++ == 0) retained += mesh.bytes;
            frame.bytes += bytes;
            retained += bytes;
        }

        private void release(Frame<T> frame) {
            retained -= frame.bytes;
            for (var sample : frame.samples) {
                if (sample.mesh != null && --sample.mesh.references == 0) retained -= sample.mesh.bytes;
            }
        }

        List<Sample<T>> samples(UUID id, long tick) {
            var frames = tracks.get(id);
            if (frames == null) return List.of();
            // Missing ticks are possible below 20 FPS. Do not search past an explicitly empty frame.
            var entry = frames.floorEntry(tick);
            return entry == null ? List.of() : entry.getValue().samples;
        }

        void replay(float partialTick, Consumer<T> draw) {
            for (var id : tracks.keySet()) {
                var track = TemporalReplayClient.get(id);
                if (track == null || !track.playing()) continue;
                for (var sample : samples(id, Math.round(track.time(partialTick)))) {
                    if (sample.visible(track)) draw.accept(sample.data());
                }
            }
        }

        void branch(UUID id, long tick) {
            var frames = tracks.get(id);
            if (frames == null) return;
            while (!frames.isEmpty() && frames.lastKey() > tick) release(frames.pollLastEntry().getValue());
        }

        void forget(UUID id) {
            var frames = tracks.remove(id);
            if (frames != null) frames.values().forEach(this::release);
        }

        void clear() {
            for (var frames : tracks.values()) frames.values().forEach(this::release);
            tracks.clear();
            retained = 0;
        }
    }
}
