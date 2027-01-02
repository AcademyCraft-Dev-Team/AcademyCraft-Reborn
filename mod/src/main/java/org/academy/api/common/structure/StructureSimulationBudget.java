package org.academy.api.common.structure;

import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.Set;

public interface StructureSimulationBudget {
    FramePlan plan(ServerLevel host, long serverTick, List<WorkItem> work, Limits limits);

    DirtyVersion invalidate(ServerLevel host, StructureRef reference, DirtyPart part);

    void record(ServerLevel host, StructureRef reference, Phase phase, long elapsedNanos, long workUnits);

    FrameMetrics metrics(ServerLevel host, long serverTick);

    enum Phase {
        TERRAIN_SCAN, TERRAIN_BUILD, GEOMETRY_BUILD, PHYSICS_STEP, CONTACTS, SNAPSHOT_ENCODE, PERSIST
    }

    enum DirtyPart {
        CONTENT, COLLISION, POSE, TERRAIN
    }

    record DirtyVersion(long content, long collision, long pose, long terrain) {
    }

    record Limits(long targetTickNanos, int terrainSections, int geometryCells,
                  int contactPairs, int snapshotBytes) {
    }

    record WorkItem(StructureRef reference, DirtyVersion version, boolean sleeping) {
    }

    record ScheduledWork(StructureRef reference, DirtyVersion version, Set<Phase> phases) {
    }

    record FramePlan(long serverTick, List<ScheduledWork> scheduled, List<WorkItem> deferred) {
    }

    record PhaseMetric(StructureRef reference, Phase phase, long elapsedNanos, long workUnits) {
    }

    record FrameMetrics(long serverTick, List<PhaseMetric> measurements) {
    }
}
