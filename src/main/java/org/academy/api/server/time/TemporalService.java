package org.academy.api.server.time;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import java.util.Set;

/** Server-authoritative entry point for time-control state. */
public interface TemporalService {
    /**
     * Adds an owner-bound temporal field. Field mutation and lease closure
     * must happen on the server thread.
     */
    TemporalFieldLease acquireField(TemporalField field);

    /**
     * Starts a bounded motion and presentation recording for one entity, a sphere or
     * the loaded part of a dimension. A dimension recording is exclusive. Spheres must
     * be disjoint and single targets must start outside them. A single target that
     * later enters a sphere retains ownership of its history. Close on the server thread.
     * @throws IllegalArgumentException for an unsupported scope, unavailable or immune target, or invalid history size
     * @throws IllegalStateException if the level is unavailable, scopes conflict or a recording budget is exceeded
     */
    default TemporalTimeline record(TemporalScope scope, int historyTicks) {
        throw new UnsupportedOperationException("This temporal service does not support timelines.");
    }

    /**
     * Starts an explicitly scoped recording on the server thread. WORLD is a best-effort
     * rewind, not a transaction over the whole save. Inspect {@link TemporalTimeline#skippedChanges()}
     * for conflicts. An implementation must never silently downgrade a WORLD request.
     */
    default TemporalTimeline record(TemporalScope scope, int historyTicks, TemporalTimeline.Profile profile) {
        if (profile == TemporalTimeline.Profile.MOTION) return record(scope, historyTicks);
        throw new UnsupportedOperationException("This temporal service does not support world state replay.");
    }

    /**
     * Register a unique, namespaced state channel before starting a WORLD recording.
     * Registration is per server, on its thread, for exactly one entity type. A new
     * registration never inherits another adapter's existing samples, even with the same id.
     */
    default TemporalReplayAdapter.Registration registerReplayAdapter(
            Identifier id, EntityType<?> type, TemporalReplayAdapter adapter
    ) {
        throw new UnsupportedOperationException("This temporal service does not support replay adapters.");
    }

    /** Effective non-spatial scale for a level-wide channel. */
    double effectiveScale(ServerLevel level, TemporalChannel channel);

    /** Effective scale at an entity, including source-specific immunity. */
    double effectiveScale(Entity entity, TemporalChannel channel);

    /** Effective scale at a block position. */
    double effectiveScale(
            ServerLevel level,
            BlockPos position,
            TemporalChannel channel
    );

    /**
     * Adds a transient immunity contribution for an entity.
     *
     * <p>The returned lease is the only supported way to remove this
     * contribution. The mutation must be performed on the server thread.</p>
     */
    TemporalImmunityLease acquireImmunity(
            Entity entity,
            Set<TemporalPauseSource> sources
    );

    /** Adds source-scoped immunity with an explicit rate policy. */
    default TemporalImmunityLease acquireImmunity(
            Entity entity, Set<TemporalPauseSource> sources, TemporalImmunityPolicy policy
    ) {
        if (policy == TemporalImmunityPolicy.HARD_PAUSE) return acquireImmunity(entity, sources);
        throw new UnsupportedOperationException("This temporal service does not support rate immunity.");
    }

    default TemporalImmunityLease acquireImmunity(
            Entity entity,
            TemporalPauseSource source
    ) {
        return acquireImmunity(entity, Set.of(source));
    }

    /**
     * Adds immunity against every hard-pause source known to this version.
     * The returned lease still owns only its own contribution.
     */
    default TemporalImmunityLease acquireTimeStopImmunity(Entity entity) {
        return acquireImmunity(entity, Set.of(TemporalPauseSource.values()));
    }

    /** Immunity to every rate change from the known sources, including positive scales. */
    default TemporalImmunityLease acquireTimeControlImmunity(Entity entity) {
        return acquireImmunity(entity, Set.of(TemporalPauseSource.values()), TemporalImmunityPolicy.ALL_RATES);
    }

    /** Whether positive rate changes from this source are ignored, in addition to hard pauses. */
    default boolean isRateImmune(Entity entity, TemporalPauseSource source) {
        return false;
    }

    boolean isImmune(Entity entity, TemporalPauseSource source);

    /** True when hard-pause immunity applies for any source, including built-in player immunity. */
    boolean isTimeStopImmune(Entity entity);
}
