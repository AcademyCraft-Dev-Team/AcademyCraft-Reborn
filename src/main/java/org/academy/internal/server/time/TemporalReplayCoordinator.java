package org.academy.internal.server.time;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalScope;
import org.academy.api.server.time.TemporalTimeline;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Server-thread ownership of replay writes. Ordinary rate fields are not competing timelines. */
final class TemporalReplayCoordinator {
    private static final int MAX_SESSIONS = 32;
    private static final int MAX_ENTITY_SLOTS = 4 * TemporalTimeline.MAX_DIMENSION_ENTITIES;
    private final Map<UUID, TemporalReplaySession> singles = new HashMap<>();
    // Replace only on admission/removal: a heartbeat can retire a session while iterating.
    private List<TemporalReplaySession> active = List.of();

    void check(ServerLevel level, TemporalScope scope) {
        int count = 0;
        int slots = capacity(scope);
        if (scope instanceof TemporalScope.Entities entities && singles.containsKey(subject(entities))) {
            throw new IllegalStateException("This entity already has a timeline");
        }
        for (var session : active) {
            slots += capacity(session.scope());
            if (session.level() != level) continue;
            count++;
            if (overlap(level, scope, session.scope())) {
                throw new IllegalStateException("Timeline conflicts with an existing recording or replay");
            }
        }
        if (count >= TemporalTimeline.MAX_TIMELINES_PER_DIMENSION || active.size() >= MAX_SESSIONS
                || slots > MAX_ENTITY_SLOTS) {
            throw new IllegalStateException("Temporal recording capacity exhausted");
        }
    }

    static int capacity(TemporalScope scope) {
        if (scope instanceof TemporalScope.Entities) return 1;
        return scope instanceof TemporalScope.Dimension
                ? TemporalTimeline.MAX_DIMENSION_ENTITIES : TemporalTimeline.MAX_REGION_ENTITIES;
    }

    private static UUID subject(TemporalScope.Entities entities) {
        return entities.entityIds().iterator().next();
    }

    private static boolean overlap(ServerLevel level, TemporalScope a, TemporalScope b) {
        if (a instanceof TemporalScope.Dimension || b instanceof TemporalScope.Dimension) return true;
        if (a instanceof TemporalScope.Sphere left && b instanceof TemporalScope.Sphere right) {
            double reach = left.radius() + right.radius();
            return left.center().distanceToSqr(right.center()) <= reach * reach;
        }
        if (a instanceof TemporalScope.Entities && b instanceof TemporalScope.Entities) return a.equals(b);
        var entity = level.getEntity(subject(a instanceof TemporalScope.Entities e ? e : (TemporalScope.Entities) b));
        var area = a instanceof TemporalScope.Sphere ? a : b;
        return entity != null && area.contains(level.dimension(), entity.position());
    }

    void add(TemporalReplaySession session) {
        var next = new ArrayList<>(active);
        next.add(session);
        active = List.copyOf(next);
        if (session.scope() instanceof TemporalScope.Entities entities) singles.put(subject(entities), session);
    }

    void remove(TemporalReplaySession session) {
        var next = new ArrayList<>(active);
        next.remove(session);
        active = List.copyOf(next);
        if (session.scope() instanceof TemporalScope.Entities entities) singles.remove(subject(entities), session);
    }

    boolean hasSingle(UUID id) {
        return singles.containsKey(id);
    }

    boolean inArea(Entity entity) {
        for (var session : active) {
            if (session.level() == entity.level()
                    && session.scope().contains(entity.level().dimension(), entity.position())) return true;
        }
        return false;
    }

    @Nullable TemporalReplaySession recording(ServerLevel level, Entity entity) {
        if (active.isEmpty()) return null;
        var single = singles.get(entity.getUUID());
        if (single != null) return single.level() == level && recordsWorld(single) ? single : null;
        for (var session : active) {
            if (session.level() == level && recordsWorld(session)
                    && session.scope().contains(level.dimension(), entity.position())) return session;
        }
        return null;
    }

    private static boolean recordsWorld(TemporalReplaySession session) {
        return session.profile() == TemporalTimeline.Profile.WORLD && session.mode() == TemporalTimeline.Mode.RECORDING;
    }

    List<TemporalTimeline> debug(ServerLevel level) {
        return active.stream().filter(session -> session.level() == level && session.debug)
                .<TemporalTimeline>map(session -> session).toList();
    }

    int stop(boolean debugOnly) {
        int count = 0;
        for (var session : active) {
            if (debugOnly && !session.debug) continue;
            session.stop();
            count++;
        }
        return count;
    }

    void tick() {
        for (var session : active) {
            if (session.mode() == TemporalTimeline.Mode.CLOSED) continue;
            try {
                session.tick();
            } catch (RuntimeException failure) {
                AcademyCraft.LOGGER.warn("Releasing failed temporal timeline {}", session.id(), failure);
                session.stop();
            }
        }
    }
}
