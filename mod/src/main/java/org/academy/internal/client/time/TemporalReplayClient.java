package org.academy.internal.client.time;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyVisualServices;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.EffectBudget;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.common.network.TemporalEntityState.Anchor;
import org.academy.internal.common.network.TemporalReplayState;
import org.academy.internal.common.network.TemporalVisualFields;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.BiConsumer;

public final class TemporalReplayClient {
    private static final Tracks TRACKS = new Tracks();
    private static @Nullable ClientLevel level;

    private TemporalReplayClient() {
    }

    public static boolean active() {
        return !TRACKS.byId.isEmpty();
    }

    public static boolean immune(Entity entity) {
        return TemporalClientRuntime.isAcademyPauseImmune(entity);
    }

    public static @Nullable Track get(UUID id) {
        return TRACKS.byId.get(id);
    }

    static @Nullable Track subject(UUID uuid) {
        return TRACKS.subjects.get(uuid);
    }

    static boolean inLevel(Level current) {
        return current == level;
    }

    public static @Nullable Track track(Entity entity) {
        if (!active() || entity.level() != level || immune(entity)
                || entity.isPassenger() || entity.isVehicle()) return null;
        return TRACKS.find(entity.getUUID(), entity.getX(), entity.getY(), entity.getZ());
    }

    public static @Nullable Track track(double x, double y, double z) {
        return TRACKS.find(null, x, y, z);
    }

    static void forEachRecording(ClientLevel current, BiConsumer<Entity, Track> record) {
        if (current != level) return;
        for (var area : TRACKS.areas) {
            if (area.playing()) continue;

            for (var entity : current.entitiesForRendering()) {
                var track = track(entity);
                if (track != null && !track.playing()) record.accept(entity, track);
            }
            return;
        }

        for (var track : TRACKS.subjects.values()) {
            if (track.playing()) continue;
            var entity = current.getEntity(track.state.subject());
            if (entity != null && track(entity) == track) record.accept(entity, track);
        }
    }

    static void receive(ClientLevel current, TemporalReplayState state) {
        if (!current.dimension().identifier().equals(state.dimension())) return;
        if (level != current) clear();
        level = current;
        TRACKS.receive(state);
    }

    static void unload(ClientLevel unloaded) {
        if (level == unloaded) clear();
    }

    static void clear() {
        level = null;
        for (var id : List.copyOf(TRACKS.byId.keySet())) TRACKS.forget(id);
    }

    static void anchor(Entity entity, @Nullable Anchor previous) {
        if (previous == null) return;
        var track = track(entity);
        if (track != null && track.start != track.state.time()) track.previous.putIfAbsent(entity, previous);
    }

    static @Nullable Vec3 position(Entity entity, float frame) {
        var track = track(entity);
        var previous = track == null ? null : track.previous.get(entity);
        return previous == null ? null : previous.position().lerp(entity.position(), frame);
    }

    public static @Nullable Anchor interpolatedAnchor(Entity entity, float frame) {
        var track = track(entity);
        var previous = track == null ? null : track.previous.get(entity);
        if (previous == null) return null;
        var position = previous.position().lerp(entity.position(), frame);
        float body = entity instanceof LivingEntity living ? living.yBodyRot : entity.getYRot();
        return new Anchor(position, Mth.rotLerp(frame, previous.yaw(), entity.getYRot()),
                Mth.lerp(frame, previous.pitch(), entity.getXRot()), Mth.rotLerp(frame, previous.bodyYaw(), body),
                Mth.rotLerp(frame, previous.headYaw(), entity.getYHeadRot()));
    }

    static void applyMotion(Entity entity, EntityRenderState state, float frame) {
        var anchor = interpolatedAnchor(entity, frame);
        if (anchor == null) return;
        var position = anchor.position();
        state.x = position.x;
        state.y = position.y;
        state.z = position.z;
        if (state instanceof LivingEntityRenderState pose) {
            float sign = pose.isUpsideDown ? -1 : 1;
            pose.bodyRot = anchor.bodyYaw();
            pose.yRot = sign * Mth.wrapDegrees(anchor.headYaw() - pose.bodyRot);
            pose.xRot = sign * anchor.pitch();
        }
    }

    static final class Tracks {
        private final Map<UUID, Track> byId = new HashMap<>();
        private final Map<UUID, Track> subjects = new HashMap<>();
        private Track[] areas = {};

        @Nullable Track find(@Nullable UUID actor, double x, double y, double z) {
            if (actor != null) {
                var subject = subjects.get(actor);
                if (subject != null) return subject;
            }
            for (var track : areas) {
                var state = track.state;
                if (state.dimensionWide() || state.center().distanceToSqr(x, y, z) <= state.radius() * state.radius()) {
                    return track;
                }
            }
            return null;
        }

        void receive(TemporalReplayState state) {
            if (state.mode() == TemporalTimeline.Mode.CLOSED) {
                forget(state.id());
                return;
            }
            var track = byId.get(state.id());
            if (track == null) {
                if (byId.size() >= TemporalTimeline.MAX_TIMELINES_PER_DIMENSION) return;
                track = new Track(state);
                byId.put(state.id(), track);
                var subject = state.subject();
                if (subject == null) indexAreas();
                else subjects.put(subject, track);
                return;
            }
            boolean branch = track.playing() && state.mode() == TemporalTimeline.Mode.RECORDING;
            track.previous.clear();
            track.start = state.mode() == TemporalTimeline.Mode.REWINDING ? track.state.time() : state.time();
            track.state = state;
            if (branch) {
                TemporalAnimationHistory.branch(track.id(), track.tick());
                TemporalParticleHistory.branch(track.id(), track.tick());
                TemporalEffectHistory.branch(track.id(), track.tick());
            }
        }

        private void forget(UUID id) {
            var track = byId.remove(id);
            if (track == null) return;
            if (track.spatial()) indexAreas();
            else subjects.remove(track.state.subject(), track);
            TemporalAnimationHistory.forget(id);
            TemporalParticleHistory.forget(id);
            TemporalEffectHistory.forget(id);
        }

        private void indexAreas() {
            areas = byId.values().stream().filter(Track::spatial).toArray(Track[]::new);
        }
    }

    public static final class Track implements AcademyVisualServices.Replay {
        private final Map<Entity, Anchor> previous = new IdentityHashMap<>();
        private TemporalReplayState state;
        private double start;
        private Track(TemporalReplayState state) {
            this.state = state;
            this.start = state.time();
        }

        @Override
        public void capture(ActiveEffect effect,
                            EffectBudget budget) {
            TemporalEffectHistory.captureGraph(this, effect.replaySubject(), effect, budget);
        }

        public UUID id() {
            return state.id();
        }

        public long firstTick() {
            return state.firstTick();
        }

        public long tick() {
            return (long) state.time();
        }

        public boolean spatial() {
            return state.subject() == null;
        }

        public boolean world() {
            return state.profile() == TemporalTimeline.Profile.WORLD;
        }

        public boolean playing() {
            return state.mode() != TemporalTimeline.Mode.RECORDING;
        }

        public boolean matches(TemporalVisualFields.Field field) {
            return spatial() && playing() && field.scale() == 0 && field.radius() == state.radius()
                    && field.x() == state.center().x && field.y() == state.center().y && field.z() == state.center().z;
        }

        public double time(float partialTick) {
            return Mth.lerp(Math.clamp(partialTick, 0, 1), start, state.time());
        }
    }
}
