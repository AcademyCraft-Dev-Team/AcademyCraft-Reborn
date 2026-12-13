package org.academy.internal.server.time;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.academy.api.server.time.*;
import org.academy.internal.common.authority.CallerAuthority;
import org.academy.internal.common.network.TemporalReplayState;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One server-thread recording per dimension; an entity cannot participate in two histories. */
final class TemporalReplaySession implements TemporalTimeline {
    private static final int MAX_ENTITIES = 256;
    static final Set<TemporalChannel> CHANNELS =
            Set.of(TemporalChannel.ENTITY, TemporalChannel.ACADEMY_SCHEDULER, TemporalChannel.CLIENT_VISUAL);
    private static final TemporalPauseSource SOURCE = TemporalPauseSource.ACADEMY_PAUSE;

    private final UUID id = UUID.randomUUID();
    private final TemporalRuntime runtime;
    private final ServerLevel level;
    private final TemporalScope scope;
    private final @Nullable UUID subject;
    private final int originalId;
    private final TemporalHistory<Map<UUID, TemporalMotion>> history;
    private final CallerAuthority.Origin owner;
    private final Set<UUID> continuous = new HashSet<>();
    private @Nullable TemporalFieldLease pause;
    private Mode mode = Mode.RECORDING;
    final boolean debug;

    TemporalReplaySession(TemporalRuntime runtime, ServerLevel level, TemporalScope scope,
                          int ticks, CallerAuthority.Origin owner, boolean debug) {
        this.runtime = runtime;
        this.level = level;
        this.scope = scope;
        this.owner = owner;
        this.debug = debug;
        subject = scope instanceof TemporalScope.Entities entities ? entities.entityIds().iterator().next() : null;
        originalId = subject == null ? -1 : level.getEntity(subject).getId();
        history = new TemporalHistory<>(ticks, capture());
    }

    @Override public UUID id() { return id; }
    @Override public TemporalScope scope() { return scope; }
    @Override public Mode mode() { return mode; }
    @Override public int availableTicks() { return mode == Mode.CLOSED ? 0 : history.available(); }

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
        if (subject != null && !eligible(level.getEntity(subject))) {
            throw new IllegalStateException("Target is immune or no longer available for time reversal");
        }
    }

    private void lock() {
        if (pause != null) return;
        pause = runtime.acquireReplayHold(scope);
        continuous.addAll(history.current().keySet());
        continuous.removeIf(uuid -> !eligible(level.getEntity(uuid)));
        for (var uuid : continuous) runtime.entityTracking().update(level.getEntity(uuid), 0);
    }

    @Override
    public void resume() {
        requireOwner("resume");
        if (mode == Mode.RECORDING) return;
        history.branch(capture());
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
        if (!CallerAuthority.sameOwner(CallerAuthority.after(TemporalReplaySession.class, method), owner)) {
            throw new SecurityException("Timeline is owned by another mod");
        }
    }

    void stop() {
        if (mode == Mode.CLOSED) return;
        mode = Mode.CLOSED;
        runtime.removeTimeline(level, this);
        try {
            sync();
        } finally {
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
            if (entity instanceof ServerPlayer player) {
                player.connection.teleport(new PositionMoveRotation(player.position(), player.getDeltaMovement(),
                        player.getYRot(), player.getXRot()), Set.of());
            }
            runtime.entityTracking().update(entity, runtime.effectiveScale(entity, TemporalChannel.ENTITY));
        }
        continuous.clear();
    }

    void tick() {
        if (level.getServer().getLevel(level.dimension()) != level || !subjectPresent()) {
            stop();
            return;
        }
        if (mode == Mode.RECORDING) {
            history.append(capture());
            sync();
            return;
        }
        continuous.removeIf(uuid -> !eligible(level.getEntity(uuid)));
        if (mode == Mode.PAUSED) {
            // Periodically initialize viewers that joined after the last cursor change.
            if (level.getServer().getTickCount() % 20 == 0) sync();
            return;
        }
        long from = history.upperTick();
        if (history.advance()) mode = Mode.PAUSED;
        sync();
        // Check intermediate frames too: a fast seek must not jump an exit or immunity gap.
        for (long t = from; t >= (long) history.time(); t--) {
            continuous.retainAll(history.frame(t).keySet());
        }
        continuous.removeIf(uuid -> !restore(uuid));
    }

    private boolean restore(UUID uuid) {
        var entity = level.getEntity(uuid);
        if (!eligible(entity)) return false;
        var state = history.current().get(uuid);
        double fraction = history.upperTick() - history.time();
        if (fraction > 0) {
            var earlier = history.frame((long) history.time()).get(uuid);
            if (earlier.entityId() != state.entityId()) return false;
            state = state.towards(earlier, fraction);
        }
        if (!state.apply(level, entity)) return false;
        runtime.entityTracking().update(entity, 0);
        return true;
    }

    private boolean subjectPresent() {
        if (subject == null) return true;
        var entity = level.getEntity(subject);
        return entity != null && entity.isAlive() && entity.getId() == originalId;
    }

    private boolean eligible(@Nullable Entity entity) {
        return entity != null && entity.isAlive() && !entity.isPassenger() && !entity.isVehicle()
                && scope.contains(level.dimension(), entity.position(), entity.getUUID())
                && !runtime.isImmune(entity, SOURCE) && !runtime.isRateImmune(entity, SOURCE);
    }

    private Map<UUID, TemporalMotion> capture() {
        if (subject != null) {
            var entity = level.getEntity(subject);
            return eligible(entity) ? Map.of(subject, TemporalMotion.capture(entity)) : Map.of();
        }
        var sphere = (TemporalScope.Sphere) scope;
        var bounds = new AABB(sphere.center(), sphere.center()).inflate(sphere.radius());
        var frame = new HashMap<UUID, TemporalMotion>();
        for (var entity : level.getEntities((Entity) null, bounds, this::eligible)) {
            if (frame.size() == MAX_ENTITIES) throw new IllegalStateException("Timeline exceeds 256 entities");
            frame.put(entity.getUUID(), TemporalMotion.capture(entity));
        }
        return frame;
    }

    void sync() {
        var sphere = scope instanceof TemporalScope.Sphere s ? s : null;
        var packet = new TemporalReplayState(level.dimension().identifier(), id, mode, history.firstTick(),
                history.time(), subject, sphere == null ? Vec3.ZERO : sphere.center(), sphere == null ? 0 : sphere.radius());
        for (var player : level.players()) {
            if (player.connection.hasChannel(TemporalReplayState.TYPE)) PacketDistributor.sendToPlayer(player, packet);
        }
    }
}
