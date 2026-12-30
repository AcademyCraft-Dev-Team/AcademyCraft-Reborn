package org.academy.internal.server.time;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.academy.api.server.time.*;
import org.academy.internal.common.authority.CallerAuthority;
import org.academy.internal.common.network.TemporalReplayState;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One independent cursor and hold. The coordinator assigns each actor to at most one writer. */
final class TemporalReplaySession implements TemporalTimeline {
    private static final EntityTypeTest<Entity, Entity> ALL = EntityTypeTest.forClass(Entity.class);
    private static final Set<TemporalChannel> CHANNELS =
            Set.of(TemporalChannel.ENTITY, TemporalChannel.ACADEMY_SCHEDULER, TemporalChannel.CLIENT_VISUAL);
    private static final Set<TemporalChannel> REGION_CHANNELS = Set.of(
            TemporalChannel.ENTITY, TemporalChannel.ACADEMY_SCHEDULER, TemporalChannel.CLIENT_VISUAL,
            TemporalChannel.BLOCK_ENTITY, TemporalChannel.SCHEDULED_BLOCK, TemporalChannel.SCHEDULED_FLUID,
            TemporalChannel.RANDOM_TICK, TemporalChannel.BLOCK_EVENT, TemporalChannel.NATURAL_SPAWNING);
    private static final TemporalPauseSource SOURCE = TemporalPauseSource.ACADEMY_PAUSE;

    private final UUID id = UUID.randomUUID();
    private final TemporalRuntime runtime;
    private final ServerLevel level;
    private final TemporalScope scope;
    private final @Nullable UUID subject;
    private final @Nullable AABB bounds;
    private final ArrayList<Entity> candidates = new ArrayList<>();
    private final int originalId;
    private final Profile profile;
    private final TemporalHistory<Map<UUID, TemporalActorFrame>> history;
    private final @Nullable TemporalBlockHistory blocks;
    private final @Nullable TemporalLifecycle life;
    private final TemporalReplayAdapters.@Nullable Recording adapters;
    private int skipped;
    private final CallerAuthority.Origin owner;
    private final Set<UUID> continuous = new HashSet<>();
    private @Nullable TemporalFieldLease pause;
    private boolean traversed;
    private Mode mode = Mode.RECORDING;
    final boolean debug;

    TemporalReplaySession(TemporalRuntime runtime, ServerLevel level, TemporalScope scope,
                          int ticks, CallerAuthority.Origin owner, boolean debug, Profile profile) {
        this.runtime = runtime;
        this.level = level;
        this.scope = scope;
        this.owner = owner;
        this.debug = debug;
        this.profile = profile;
        subject = scope instanceof TemporalScope.Entities(var entityIds) ? entityIds.iterator().next() : null;
        bounds = scope instanceof TemporalScope.Sphere sphere
                ? new AABB(sphere.center(), sphere.center()).inflate(sphere.radius()) : null;
        if (subject == null) {
            originalId = -1;
        } else {
            var entity = level.getEntity(subject);
            if (entity == null) throw new IllegalArgumentException("Target must be loaded in the timeline dimension");
            originalId = entity.getId();
        }
        life = profile == Profile.WORLD ? new TemporalLifecycle(runtime, level, scope) : null;
        adapters = profile == Profile.WORLD ? runtime.replayAdapters().open() : null;
        history = new TemporalHistory<>(ticks, capture(Map.of()));
        blocks = profile == Profile.WORLD && subject == null ? new TemporalBlockHistory(level, scope) : null;
    }

    ServerLevel level() { return level; }
    @Override public @NonNull UUID id() { return id; }
    @Override public @NonNull TemporalScope scope() { return scope; }
    @Override public @NonNull Mode mode() { return mode; }
    @Override public int availableTicks() { return mode == Mode.CLOSED ? 0 : history.available(); }
    @Override public @NonNull Profile profile() { return profile; }
    @Override public int skippedChanges() {
        return skipped + (blocks == null ? 0 : blocks.skipped()) + (life == null ? 0 : life.skipped())
                + (adapters == null ? 0 : adapters.skipped());
    }

    @Override
    public int rewind(int ticks, double speed) {
        requireOwner("rewind");
        requireTarget();
        int count = history.rewind(ticks, speed);
        if (count == 0) return 0;
        lock();
        mode = Mode.REWINDING;
        sync();
        return count;
    }

    @Override
    public void pause() {
        requireOwner("pause");
        requireTarget();
        lock();
        mode = Mode.PAUSED;
        sync();
    }

    private void requireTarget() {
        if (subject != null && !liveSubject(subject) && noPendingDeath()) {
            throw new IllegalStateException("Target is immune or no longer available for time reversal");
        }
    }

    private void lock() {
        if (pause != null) return;
        try {
            if (blocks != null) blocks.lock(history.upperTick(), history.firstTick());
        } catch (IllegalStateException overflow) {
            stop();
            throw overflow;
        }
        pause = runtime.acquireReplayHold(scope, blocks == null ? CHANNELS : REGION_CHANNELS);
        traversed = false;
        continuous.addAll(history.current().keySet());
        continuous.removeIf(uuid -> !eligible(level.getEntity(uuid)));
        for (var uuid : continuous) runtime.entityTracking().update(level.getEntity(uuid), 0);
    }

    @Override
    public void resume() {
        requireOwner("resume");
        if (mode == Mode.RECORDING) return;
        // A plain pause can happen between an event and its first post-event sample.
        if (traversed) {
            // Do not bridge an immunity/visibility gap by resuming at that gap.
            Map<UUID, TemporalActorFrame> endpoint;
            try {
                endpoint = new HashMap<>(capture(history.frame((long) history.time())));
            } catch (RuntimeException failure) {
                // An area can exceed its recording budget while held. Never strand the pause.
                stop();
                throw failure;
            }
            endpoint.keySet().retainAll(continuous);
            history.branch(endpoint);
            if (life != null) life.branch(history.upperTick());
        }
        if (blocks != null) blocks.branch(history.upperTick());
        if (adapters != null) adapters.resume();
        mode = Mode.RECORDING;
        sync();
        unlock();
    }

    @Override
    public void close() {
        if (mode == Mode.CLOSED) return;
        requireOwner("close");
        stop();
    }

    private void requireOwner(String method) {
        if (!level.getServer().isSameThread() || mode == Mode.CLOSED) {
            throw new IllegalStateException("Timeline is closed or accessed off the server thread");
        }
        runtime.replayAdapters().requireIdle();
        if (!CallerAuthority.sameOwner(CallerAuthority.after(TemporalReplaySession.class, method), owner)) {
            throw new SecurityException("Timeline is owned by another mod");
        }
    }

    void stop() {
        if (mode == Mode.CLOSED) return;
        mode = Mode.CLOSED;
        runtime.removeTimeline(this);
        try {
            sync();
        } finally {
            if (blocks != null) blocks.close();
            if (life != null) life.clear();
            history.clear();
            unlock();
        }
    }

    private void unlock() {
        if (pause == null) return;
        pause.close();
        pause = null;
        for (var uuid : continuous) {
            var entity = level.getEntity(uuid);
            if (!eligible(entity)) continue;
            if (entity instanceof ServerPlayer player && player.connection != null) {
                player.connection.teleport(new PositionMoveRotation(player.position(), player.getDeltaMovement(),
                        player.getYRot(), player.getXRot()), Set.of());
            }
            runtime.entityTracking().update(entity, runtime.effectiveScale(entity, TemporalChannel.ENTITY));
        }
        continuous.clear();
    }

    void tick() {
        if (level.getServer().getLevel(level.dimension()) != level
                || subject != null && !subjectPresent(level.getEntity(subject)) && noPendingDeath()) {
            stop();
            return;
        }
        if (mode == Mode.RECORDING) {
            history.append(capture(history.current()));
            if (blocks != null) blocks.sample(history.upperTick(), history.firstTick());
            if (life != null) life.trim(history.firstTick());
            sync();
            return;
        }
        continuous.removeIf(uuid -> !eligible(level.getEntity(uuid)));
        if (blocks != null) blocks.validate();
        if (life != null) life.validate();
        if (mode == Mode.PAUSED) {
            // Periodically initialize viewers that joined after the last cursor change.
            if (level.getServer().getTickCount() % 20 == 0) sync();
            return;
        }
        long from = (long) history.time();
        if (history.advance()) mode = Mode.PAUSED;
        traversed = true;
        sync();
        // A seek must cross each discrete transition exactly once, even at fractional speeds.
        if (life != null) life.rewind(from, history.frame(from), continuous);
        for (long t = from - 1; t >= (long) history.time(); t--) {
            var frame = history.frame(t);
            if (blocks != null) blocks.rewind(t + 1, t);
            if (life != null) life.rewind(t, frame, continuous);
            continuous.retainAll(frame.keySet());
            if (life != null) {
                var later = adapters == null ? null : history.frame(t + 1);
                continuous.removeIf(uuid -> !restoreState(uuid, frame.get(uuid), later == null ? null : later.get(uuid)));
            }
        }
        continuous.removeIf(uuid -> !restore(uuid));
    }

    private boolean restoreState(UUID uuid, TemporalActorFrame state, @Nullable TemporalActorFrame later) {
        var entity = level.getEntity(uuid);
        if (!eligible(entity) || !state.motion().apply(level, entity, recordedId(entity))) {
            skipped++;
            return false;
        }
        if (state.living() != null && entity instanceof LivingEntity living && !state.living().restore(living)) {
            skipped++;
        }
        if (adapters != null && eligible(entity)) {
            var expected = later != null && later.motion().entityId() == state.motion().entityId() ? later.custom() : null;
            adapters.restore(entity, expected, state.custom());
        }
        return true;
    }

    private boolean restore(UUID uuid) {
        var entity = level.getEntity(uuid);
        if (!eligible(entity)) return false;
        var earlier = history.frame((long) history.time()).get(uuid);
        if (earlier == null) return false;
        var state = earlier.motion();
        double fraction = history.upperTick() - history.time();
        if (fraction > 0) {
            var later = history.current().get(uuid);
            if (later != null) {
                if (later.motion().entityId() != state.entityId()) return false;
                state = later.motion().towards(state, fraction);
            }
        }
        // Integer WORLD seeks already applied the final motion while crossing the discrete frame.
        int recorded = recordedId(entity);
        if (state.entityId() != recorded || !state.matches(entity) && !state.apply(level, entity, recorded)) return false;
        runtime.entityTracking().update(entity, 0);
        return true;
    }

    private int recordedId(Entity entity) {
        return life == null ? entity.getId() : life.recordedId(entity);
    }

    private boolean liveSubject(UUID id) {
        var entity = level.getEntity(id);
        return subjectPresent(entity) && eligible(entity);
    }

    private boolean noPendingDeath() {
        return life == null || !life.pending(subject);
    }

    private boolean subjectPresent(@Nullable Entity entity) {
        return entity != null && entity.isAlive() && recordedId(entity) == originalId;
    }

    private boolean eligible(@Nullable Entity entity) {
        return entity != null && entity.isAlive() && !entity.isPassenger() && !entity.isVehicle()
                && scope.contains(level.dimension(), entity.position(), entity.getUUID())
                && (subject != null || !runtime.hasSingleTimeline(entity.getUUID()))
                && !runtime.isImmune(entity, SOURCE) && !runtime.isRateImmune(entity, SOURCE);
    }

    void spawned(Entity entity) {
        if (life != null && subject == null && eligible(entity)) {
            life.spawned(history.upperTick(), entity);
        }
    }

    @Nullable TemporalDeath death(LivingEntity entity) {
        if (life == null) return null;
        return life.death(history.upperTick(), entity, history.current().get(entity.getUUID()));
    }

    private TemporalActorFrame snapshot(Entity entity, @Nullable TemporalActorFrame previous) {
        int recorded = recordedId(entity);
        if (previous != null && previous.motion().entityId() != recorded) previous = null;
        var state = life != null && entity instanceof LivingEntity living
                ? TemporalLivingFrame.capture(living, previous == null ? null : previous.living()) : null;
        var custom = adapters == null ? null : adapters.capture(entity, previous == null ? null : previous.custom());
        if (previous != null && previous.living() == state && previous.custom() == custom
                && previous.motion().matches(entity)) return previous;
        return new TemporalActorFrame(TemporalMotion.capture(entity, recorded), state, custom);
    }

    private Map<UUID, TemporalActorFrame> capture(Map<UUID, TemporalActorFrame> previous) {
        if (adapters != null) adapters.beginFrame();
        if (subject != null) {
            var entity = level.getEntity(subject);
            if (!eligible(entity)) return Map.of();
            var prior = previous.get(subject);
            var frame = snapshot(entity, prior);
            return frame == prior ? previous : Map.of(subject, frame);
        }
        int limit = TemporalReplayCoordinator.capacity(scope);
        try {
            // Bound the query itself, before copying equipment or invoking any external samplers.
            if (bounds == null) level.getEntities(ALL, this::eligible, candidates, limit + 1);
            else level.getEntities(ALL, bounds, this::eligible, candidates, limit + 1);
            if (candidates.size() > limit) throw new IllegalStateException("Timeline exceeds " + limit + " entities");
            return sampleCandidates(previous);
        } finally {
            candidates.clear();
        }
    }

    private Map<UUID, TemporalActorFrame> sampleCandidates(Map<UUID, TemporalActorFrame> previous) {
        int size = candidates.size();
        if (size == 0) return Map.of();
        Map<UUID, TemporalActorFrame> frame = size == previous.size() ? null : HashMap.newHashMap(size);
        for (int i = 0; i < size; i++) {
            var entity = candidates.get(i);
            var uuid = entity.getUUID();
            var prior = previous.get(uuid);
            var next = snapshot(entity, prior);
            if (frame == null) {
                if (next == prior) continue;
                // Allocate only on the first difference; unchanged frames share the entire map.
                frame = HashMap.newHashMap(size);
                for (int j = 0; j < i; j++) {
                    var key = candidates.get(j).getUUID();
                    frame.put(key, previous.get(key));
                }
            }
            frame.put(uuid, next);
        }
        return frame == null ? previous : frame;
    }

    void sync() {
        if (level.players().isEmpty()) return;
        var sphere = scope instanceof TemporalScope.Sphere s ? s : null;
        var packet = new TemporalReplayState(level.dimension().identifier(), id, mode, history.firstTick(),
                history.time(), subject, sphere == null ? Vec3.ZERO : sphere.center(), sphere == null ? 0 : sphere.radius(),
                profile);
        for (var player : level.players()) {
            if (TemporalEntityTracking.canSend(player, TemporalReplayState.TYPE)) {
                PacketDistributor.sendToPlayer(player, packet);
            }
        }
    }
}
