package org.academy.api.server.time;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import java.util.Set;

public interface TemporalService {

    TemporalFieldLease acquireField(TemporalField field);

    default TemporalTimeline record(TemporalScope scope, int historyTicks) {
        throw new UnsupportedOperationException("This temporal service does not support timelines.");
    }

    default TemporalTimeline record(TemporalScope scope, int historyTicks, TemporalTimeline.Profile profile) {
        if (profile == TemporalTimeline.Profile.MOTION) return record(scope, historyTicks);
        throw new UnsupportedOperationException("This temporal service does not support world state replay.");
    }

    default TemporalReplayAdapter.Registration registerReplayAdapter(
            ResourceLocation id, EntityType<?> type, TemporalReplayAdapter adapter
    ) {
        throw new UnsupportedOperationException("This temporal service does not support replay adapters.");
    }

    double effectiveScale(ServerLevel level, TemporalChannel channel);

    double effectiveScale(Entity entity, TemporalChannel channel);

    double effectiveScale(
            ServerLevel level,
            BlockPos position,
            TemporalChannel channel
    );

    TemporalImmunityLease acquireImmunity(
            Entity entity,
            Set<TemporalPauseSource> sources
    );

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

    default TemporalImmunityLease acquireTimeStopImmunity(Entity entity) {
        return acquireImmunity(entity, Set.of(TemporalPauseSource.values()));
    }

    default TemporalImmunityLease acquireTimeControlImmunity(Entity entity) {
        return acquireImmunity(entity, Set.of(TemporalPauseSource.values()), TemporalImmunityPolicy.ALL_RATES);
    }

    default boolean isRateImmune(Entity entity, TemporalPauseSource source) {
        return false;
    }

    boolean isImmune(Entity entity, TemporalPauseSource source);

    boolean isTimeStopImmune(Entity entity);
}
