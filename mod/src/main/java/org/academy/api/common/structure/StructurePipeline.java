package org.academy.api.common.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

public interface StructurePipeline {

    CaptureSlice advanceCapture(ServerLevel host, UUID transactionId, WorkLimit limit);

    Geometry compileGeometry(GeometryInput input, WorkLimit limit);

    TerrainReceipt publishTerrain(ServerLevel host, TerrainPublication publication);

    SubstepForce controlSubstep(StructurePhysicsControl command, StructureMotionState motion, double seconds);

    LiftState advanceLift(LiftRequest request, LiftState previous, StructureDynamics.State actual, long serverTick);

    PoseSample samplePose(List<PoseFrame> history, double serverTick, double maximumExtrapolationTicks);

    MeshPlan planMesh(MeshRequest request);

    enum CaptureStage {PREPARE, STAGE, DURABLE, COMMIT, PUBLISH, COMPLETE, FAILED}

    enum PublicationStatus {APPLIED, STALE, INCOMPLETE, UNAVAILABLE}

    enum LiftPhase {LIFTING, HOVERING, LAUNCHED, BLOCKED, EXPIRED, CANCELLED}

    record WorkLimit(long maximumNanos, int maximumCells, int maximumPublications) {
    }

    record CaptureSlice(CaptureStage stage, int processedCells, boolean durable, String detail) {
    }

    record Epoch(StructureRef reference, UUID runtimeId, long revision) {
    }

    record CellShape(BlockPos localCell, List<AABB> boxes, int material) {
        public CellShape {
            localCell = localCell.immutable();
            boxes = List.copyOf(boxes);
        }
    }

    record GeometryInput(Epoch epoch, List<CellShape> cells, boolean terrain) {
        public GeometryInput {
            cells = List.copyOf(cells);
        }
    }

    record ShapePart(AABB bounds, int material) {
    }

    record Geometry(Epoch epoch, List<ShapePart> parts, int visitedCells, boolean complete) {
        public Geometry {
            parts = List.copyOf(parts);
        }
    }

    record TerrainSection(long sectionKey, long sourceRevision, Geometry geometry) {
    }

    record TerrainPublication(Epoch epoch, long coverageGeneration, List<TerrainSection> sections,
                              List<Long> requiredSections) {
        public TerrainPublication {
            sections = List.copyOf(sections);
            requiredSections = List.copyOf(requiredSections);
        }
    }

    record TerrainReceipt(PublicationStatus status, long appliedGeneration, String detail) {
    }

    record SubstepForce(Vec3 force, Vec3 torque, Vec3 worldPoint) {
    }

    record LiftRequest(Epoch epoch, Vec3 sourceCenter, double rise, int hoverTicks, long liftDeadlineTick) {
    }

    record LiftState(Epoch epoch, LiftPhase phase, long arrivalTick, long hoverDeadlineTick, String detail) {
    }

    record PoseFrame(Epoch epoch, long sequence, long serverTick, StructurePose pose,
                     Vec3 linearVelocity, Vec3 angularVelocity, boolean teleport) {
    }

    record PoseSample(Epoch epoch, StructurePose pose, long sequence, boolean extrapolated, boolean stale) {
    }

    record MeshRequest(Epoch epoch, long lightingRevision, long resourceEpoch, List<Long> dirtySections,
                       int cellCount, boolean containsBlockEntities) {
        public MeshRequest {
            dirtySections = List.copyOf(dirtySections);
        }
    }

    record MeshPlan(List<Long> rebuildSections, boolean reuseGeometry, boolean renderBlockEntitiesSeparately) {
        public MeshPlan {
            rebuildSections = List.copyOf(rebuildSections);
        }
    }
}
