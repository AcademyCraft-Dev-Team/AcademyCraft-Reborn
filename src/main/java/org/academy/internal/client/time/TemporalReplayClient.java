package org.academy.internal.client.time;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.common.network.TemporalEntityState.Anchor;
import org.academy.internal.common.network.TemporalReplayState;
import org.academy.internal.common.network.TemporalVisualFields;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

/** Client-thread projection of the server's current recording. Never drives gameplay ticks. */
public final class TemporalReplayClient {
    private static @Nullable Track current;

    private TemporalReplayClient() {}

    public static boolean active() {
        return current != null;
    }

    public static boolean immune(Entity entity) {
        return TemporalClientRuntime.isAcademyPauseImmune(entity);
    }

    public static @Nullable Track get(UUID id) {
        return current != null && current.id().equals(id) ? current : null;
    }

    public static @Nullable Track track(Entity entity) {
        var track = current;
        if (track == null || entity.level() != track.level || immune(entity)
                || entity.isPassenger() || entity.isVehicle()) return null;
        if (!track.spatial()) return entity.getUUID().equals(track.state.subject()) ? track : null;
        return track(entity.getX(), entity.getY(), entity.getZ());
    }

    public static @Nullable Track track(double x, double y, double z) {
        var track = current;
        if (track == null || !track.spatial()) return null;
        var state = track.state;
        return state.center().distanceToSqr(x, y, z) <= state.radius() * state.radius() ? track : null;
    }

    static void receive(ClientLevel level, TemporalReplayState state) {
        if (!level.dimension().identifier().equals(state.dimension())) return;
        if (state.mode() == TemporalTimeline.Mode.CLOSED) {
            if (get(state.id()) != null) clear();
            return;
        }
        if (current == null || current.level != level || !current.id().equals(state.id())) {
            clear();
            current = new Track(level, state);
            return;
        }
        var track = current;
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

    static void unload(ClientLevel level) {
        if (current != null && current.level == level) clear();
    }

    static void clear() {
        if (current == null) return;
        var id = current.id();
        current = null;
        TemporalAnimationHistory.forget(id);
        TemporalParticleHistory.forget(id);
        TemporalEffectHistory.forget(id);
    }

    public static final class Track {
        private final ClientLevel level;
        private final Map<Entity, Anchor> previous = new IdentityHashMap<>();
        private TemporalReplayState state;
        private double start;

        private Track(ClientLevel level, TemporalReplayState state) {
            this.level = level;
            this.state = state;
            this.start = state.time();
        }

        public UUID id() { return state.id(); }
        public long firstTick() { return state.firstTick(); }
        public long tick() { return (long) state.time(); }
        public boolean spatial() { return state.subject() == null; }
        public boolean world() { return state.profile() == TemporalTimeline.Profile.WORLD; }
        public boolean playing() { return state.mode() != TemporalTimeline.Mode.RECORDING; }
        public boolean matches(TemporalVisualFields.Field field) {
            return spatial() && playing() && field.scale() == 0 && field.radius() == state.radius()
                    && field.x() == state.center().x && field.y() == state.center().y && field.z() == state.center().z;
        }

        public double time(float partialTick) {
            return Mth.lerp((double) Math.clamp(partialTick, 0, 1), start, state.time());
        }
    }

    static void anchor(Entity entity, @Nullable Anchor previous) {
        if (previous == null || current == null || current.start == current.state.time()) return;
        var track = track(entity);
        if (track != null) track.previous.putIfAbsent(entity, previous);
    }

    static @Nullable Vec3 position(Entity entity, float frame) {
        if (current == null || current.previous.isEmpty()) return null;
        var previous = current.previous.get(entity);
        return previous != null && track(entity) != null ? previous.position().lerp(entity.position(), frame) : null;
    }

    public static @Nullable Anchor interpolatedAnchor(Entity entity, float frame) {
        var position = position(entity, frame);
        if (position == null) return null;
        var previous = current.previous.get(entity);
        float body = entity instanceof net.minecraft.world.entity.LivingEntity living ? living.yBodyRot : entity.getYRot();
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
}
