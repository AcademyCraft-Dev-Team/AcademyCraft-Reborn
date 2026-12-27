package org.academy.api.common.structure.upgrade;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructureCaptureRequest;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureRef;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public interface StructureExtraction {
    int MAX_DURATION_TICKS = 1_200;
    int MAX_PATH_POINTS = 512;
    int MAX_BLOCKED_CELLS = 256;
    int MAX_SHAPE_TESTS = 262_144;
    double MAX_LIFT_HEIGHT = 64.0;
    double MAX_RETREAT_DISTANCE = 2.0;

    StructureOperation.Result<CapturePlan> planCapture(StructureOperation.ActorContext context,
                                                       CaptureRequest request);

    StructureOperation.Result<Plan> bindCapture(StructureOperation.Context context, BindCaptureRequest request);

    StructureOperation.Result<Plan> plan(StructureOperation.Context context, PlanRequest request);

    StructureOperation.Result<Snapshot> begin(StructureOperation.Context context, BeginRequest request);

    StructureOperation.Result<Snapshot> status(StructureOperation.Context context, StatusRequest request);

    StructureOperation.Result<Snapshot> cancel(StructureOperation.Context context, CancelRequest request);

    enum Phase { PREPARING, EXTRACTING, CLEAR, HOVERING, RELEASED, BLOCKED, CANCELLED, EXPIRED }

    enum SourceKind { NEW_CAPTURE, EXISTING_STRUCTURE }

    record Limits(double maxLinearSpeed, double maxLinearAcceleration, double maxForce,
                  double maxRetreatDistance, int maxShapeTests) {
        public static final double MAX_FORCE = 1_000_000.0;

        public Limits {
            positive(maxLinearSpeed, 100.0, "maxLinearSpeed");
            positive(maxLinearAcceleration, 1_000.0, "maxLinearAcceleration");
            positive(maxForce, MAX_FORCE, "maxForce");
            nonnegative(maxRetreatDistance, MAX_RETREAT_DISTANCE, "maxRetreatDistance");
            count(maxShapeTests, MAX_SHAPE_TESTS, "maxShapeTests");
        }
    }

    record CaptureRequest(UUID controlId, StructureCaptureRequest capture, double liftHeight,
                          int extractionTimeoutTicks, int hoverTicks, Limits limits) {
        public CaptureRequest {
            Objects.requireNonNull(controlId, "controlId");
            Objects.requireNonNull(capture, "capture");
            if (!capture.physical() || capture.positions().isEmpty()
                    || capture.positions().size() > capture.maximumBlocks()) {
                throw new IllegalArgumentException("Extraction requires a nonempty physical capture within budget");
            }
            long minX = Long.MAX_VALUE, minY = Long.MAX_VALUE, minZ = Long.MAX_VALUE;
            long maxX = Long.MIN_VALUE, maxY = Long.MIN_VALUE, maxZ = Long.MIN_VALUE;
            for (var position : capture.positions()) {
                minX = Math.min(minX, position.getX());
                minY = Math.min(minY, position.getY());
                minZ = Math.min(minZ, position.getZ());
                maxX = Math.max(maxX, position.getX());
                maxY = Math.max(maxY, position.getY());
                maxZ = Math.max(maxZ, position.getZ());
            }
            if (maxX - minX + 1 > capture.maximumSpan() || maxY - minY + 1 > capture.maximumSpan()
                    || maxZ - minZ + 1 > capture.maximumSpan()) {
                throw new IllegalArgumentException("Capture source exceeds span budget");
            }
            positive(liftHeight, MAX_LIFT_HEIGHT, "liftHeight");
            count(extractionTimeoutTicks, MAX_DURATION_TICKS, "extractionTimeoutTicks");
            if (hoverTicks < 0 || hoverTicks > MAX_DURATION_TICKS) {
                throw new IllegalArgumentException("Invalid hoverTicks");
            }
            Objects.requireNonNull(limits, "limits");
        }
    }

    record CapturePlan(UUID planId, UUID actorId, ResourceLocation hostDimension, String sourceContentDigest,
                       long terrainRevision, long expiresAtGameTime, CaptureRequest request,
                       List<Vec3> worldPath, List<BlockPos> blockedCells) {
        public CapturePlan {
            Objects.requireNonNull(planId, "planId");
            Objects.requireNonNull(actorId, "actorId");
            Objects.requireNonNull(hostDimension, "hostDimension");
            Objects.requireNonNull(sourceContentDigest, "sourceContentDigest");
            if (!sourceContentDigest.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Source digest must be lowercase SHA-256");
            }
            revision(terrainRevision, "terrainRevision");
            revision(expiresAtGameTime, "expiresAtGameTime");
            Objects.requireNonNull(request, "request");
            Objects.requireNonNull(worldPath, "worldPath");
            Objects.requireNonNull(blockedCells, "blockedCells");
            if (worldPath.size() > MAX_PATH_POINTS || blockedCells.size() > MAX_BLOCKED_CELLS) {
                throw new IllegalArgumentException("Capture preview exceeds budget");
            }
            worldPath = worldPath.stream().map(point ->
                    finiteVector(point, 30_000_000.0, "worldPath point")).toList();
            blockedCells = blockedCells.stream().map(position ->
                    Objects.requireNonNull(position, "blocked cell").immutable()).toList();
        }
    }

    record BindCaptureRequest(UUID controlId, UUID planId, UUID captureOperationId) {
        public BindCaptureRequest {
            Objects.requireNonNull(controlId, "controlId");
            Objects.requireNonNull(planId, "planId");
            Objects.requireNonNull(captureOperationId, "captureOperationId");
        }
    }

    record PlanRequest(UUID controlId, SourceKind sourceKind, StructurePose sourcePose,
                       Vec3 localCenterOfMass, double liftHeight, int extractionTimeoutTicks,
                       int hoverTicks, Limits limits) {
        public PlanRequest {
            Objects.requireNonNull(controlId, "controlId");
            Objects.requireNonNull(sourceKind, "sourceKind");
            Objects.requireNonNull(sourcePose, "sourcePose");
            finiteVector(sourcePose.worldOrigin(), 30_000_000.0, "sourcePose.worldOrigin");
            localCenterOfMass = finiteVector(localCenterOfMass, 1_000_000.0, "localCenterOfMass");
            positive(liftHeight, MAX_LIFT_HEIGHT, "liftHeight");
            count(extractionTimeoutTicks, MAX_DURATION_TICKS, "extractionTimeoutTicks");
            if (hoverTicks < 0 || hoverTicks > MAX_DURATION_TICKS) {
                throw new IllegalArgumentException("hoverTicks outside [0, " + MAX_DURATION_TICKS + "]");
            }
            Objects.requireNonNull(limits, "limits");
        }
    }

    record Plan(UUID planId, StructureRef reference, UUID runtimeId, long contentRevision,
                long poseRevision, long terrainRevision, long expiresAtGameTime,
                PlanRequest request, List<Vec3> worldPath, List<BlockPos> blockedCells) {
        public Plan {
            Objects.requireNonNull(planId, "planId");
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(runtimeId, "runtimeId");
            revision(contentRevision, "contentRevision");
            revision(poseRevision, "poseRevision");
            revision(terrainRevision, "terrainRevision");
            revision(expiresAtGameTime, "expiresAtGameTime");
            Objects.requireNonNull(request, "request");
            Objects.requireNonNull(worldPath, "worldPath");
            Objects.requireNonNull(blockedCells, "blockedCells");
            if (worldPath.size() > MAX_PATH_POINTS || blockedCells.size() > MAX_BLOCKED_CELLS) {
                throw new IllegalArgumentException("Extraction plan exceeds preview budget");
            }
            worldPath = worldPath.stream().map(point ->
                    finiteVector(point, 30_000_000.0, "worldPath point")).toList();
            blockedCells = blockedCells.stream().map(position ->
                    Objects.requireNonNull(position, "blocked cell").immutable()).toList();
        }
    }

    record BeginRequest(UUID controlId, UUID planId) {
        public BeginRequest {
            Objects.requireNonNull(controlId, "controlId");
            Objects.requireNonNull(planId, "planId");
        }
    }

    record StatusRequest(UUID controlId, UUID operationId) {
        public StatusRequest {
            Objects.requireNonNull(controlId, "controlId");
            Objects.requireNonNull(operationId, "operationId");
        }
    }

    record CancelRequest(UUID controlId, UUID operationId) {
        public CancelRequest {
            Objects.requireNonNull(controlId, "controlId");
            Objects.requireNonNull(operationId, "operationId");
        }
    }

    record Snapshot(UUID operationId, UUID controlId, Phase phase, double achievedRise,
                    int stableHoverTicks, long elapsedTicks, Optional<Vec3> obstructionPoint) {
        public Snapshot {
            Objects.requireNonNull(operationId, "operationId");
            Objects.requireNonNull(controlId, "controlId");
            Objects.requireNonNull(phase, "phase");
            if (!Double.isFinite(achievedRise)) throw new IllegalArgumentException("achievedRise must be finite");
            if (stableHoverTicks < 0 || stableHoverTicks > MAX_DURATION_TICKS) {
                throw new IllegalArgumentException("Invalid stableHoverTicks");
            }
            revision(elapsedTicks, "elapsedTicks");
            obstructionPoint = Objects.requireNonNull(obstructionPoint, "obstructionPoint")
                    .map(point -> finiteVector(point, 30_000_000.0, "obstructionPoint"));
        }
    }

    private static Vec3 finiteVector(Vec3 value, double maximum, String name) {
        Objects.requireNonNull(value, name);
        if (!Double.isFinite(value.x) || !Double.isFinite(value.y) || !Double.isFinite(value.z)
                || Math.abs(value.x) > maximum || Math.abs(value.y) > maximum || Math.abs(value.z) > maximum) {
            throw new IllegalArgumentException(name + " must be finite and in bounds");
        }
        return new Vec3(value.x, value.y, value.z);
    }

    private static void positive(double value, double maximum, String name) {
        nonnegative(value, maximum, name);
        if (value == 0.0) throw new IllegalArgumentException(name + " must be positive");
    }

    private static void nonnegative(double value, double maximum, String name) {
        if (!Double.isFinite(value) || value < 0.0 || value > maximum) {
            throw new IllegalArgumentException(name + " outside [0, " + maximum + "]");
        }
    }

    private static void count(int value, int maximum, String name) {
        if (value <= 0 || value > maximum) throw new IllegalArgumentException(name + " outside (0, " + maximum + "]");
    }

    private static void revision(long value, String name) {
        if (value < 0) throw new IllegalArgumentException(name + " cannot be negative");
    }
}
