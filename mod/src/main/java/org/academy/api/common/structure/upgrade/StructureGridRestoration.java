package org.academy.api.common.structure.upgrade;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureRef;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public interface StructureGridRestoration {
    int MAX_PREVIEW_CELLS = 4_096;
    int MAX_HOLD_TICKS = 1_200;

    StructureOperation.Result<Preview> preview(Access access, Options options);

    StructureOperation.Result<Progress> request(Access access, Request request);

    StructureOperation.Result<Progress> status(ServerLevel host, RestorationActor actor, UUID operationId);

    StructureOperation.Result<Progress> cancel(Access access, UUID operationId);

    StructureOperation.Result<Hold> hold(StructureOperation.Context context, HoldRequest request);

    StructureOperation.Result<Hold> renewHold(StructureOperation.Context context, UUID holdId,
                                              HoldRequest request);

    StructureOperation.Result<Void> releaseHold(StructureOperation.Context context, UUID holdId);

    enum Alignment {
        UPRIGHT_NEAREST_YAW
    }

    enum Cause {
        MARKED_REST,
        EXPLICIT_REQUEST,
        ADMINISTRATIVE_REQUEST,
        CHUNK_UNLOAD
    }

    enum Phase {
        REST_CANDIDATE,
        PLANNING,
        RESTORING,
        DEFERRED,
        RESTORED,
        CANCELLED,
        RECOVERY_REQUIRED
    }

    enum HoldReason {
        EXTRACTION,
        HOVER,
        PRECISION_CONTROL,
        TRACTION,
        JOINT,
        MENU,
        CONTENT_TRANSACTION,
        IMPACT_TRANSACTION
    }

    record RestorationActor(Optional<UUID> ownerId, ResourceLocation policyId) {
        public RestorationActor {
            Objects.requireNonNull(ownerId, "ownerId");
            Objects.requireNonNull(policyId, "policyId");
        }
    }

    record Access(ServerLevel host, StructureRef reference, RestorationActor actor) {
        public Access {
            Objects.requireNonNull(host, "host");
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(actor, "actor");
        }
    }

    record Options(Alignment alignment) {
        public Options {
            Objects.requireNonNull(alignment, "alignment");
        }
    }

    record Placement(BlockPos localPosition, BlockPos targetPosition) {
        public Placement {
            localPosition = Objects.requireNonNull(localPosition, "localPosition").immutable();
            targetPosition = Objects.requireNonNull(targetPosition, "targetPosition").immutable();
        }
    }

    record Preview(UUID previewId, StructureRef reference, UUID runtimeId, long contentRevision,
                   long terrainRevision, StructurePose sourcePose, StructurePose alignedPose,
                   List<Placement> placements) {
        public Preview {
            Objects.requireNonNull(previewId, "previewId");
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(runtimeId, "runtimeId");
            Objects.requireNonNull(sourcePose, "sourcePose");
            Objects.requireNonNull(alignedPose, "alignedPose");
            if (contentRevision < 0 || terrainRevision < 0) {
                throw new IllegalArgumentException("preview revisions cannot be negative");
            }
            Objects.requireNonNull(placements, "placements");
            if (placements.isEmpty() || placements.size() > MAX_PREVIEW_CELLS) {
                throw new IllegalArgumentException("preview cell count is outside the bounded range");
            }
            placements = List.copyOf(placements);
            var sources = new HashSet<BlockPos>();
            var targets = new HashSet<BlockPos>();
            for (var placement : placements) {
                if (!sources.add(placement.localPosition()) || !targets.add(placement.targetPosition())) {
                    throw new IllegalArgumentException("preview cell mapping must be one-to-one");
                }
            }
        }
    }

    record Request(UUID previewId, Cause cause) {
        public Request {
            Objects.requireNonNull(previewId, "previewId");
            Objects.requireNonNull(cause, "cause");
        }
    }

    record Progress(UUID operationId, StructureRef reference, Phase phase, int totalCells,
                    int completedCells) {
        public Progress {
            Objects.requireNonNull(operationId, "operationId");
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(phase, "phase");
            if (totalCells < 1 || totalCells > MAX_PREVIEW_CELLS
                    || completedCells < 0 || completedCells > totalCells) {
                throw new IllegalArgumentException("invalid restoration progress counts");
            }
            if (phase == Phase.RESTORED && completedCells != totalCells) {
                throw new IllegalArgumentException("restored operations must own all completed cells");
            }
        }
    }

    record HoldRequest(UUID controllerId, HoldReason reason, int leaseTicks) {
        public HoldRequest {
            Objects.requireNonNull(controllerId, "controllerId");
            Objects.requireNonNull(reason, "reason");
            if (leaseTicks < 1 || leaseTicks > MAX_HOLD_TICKS) {
                throw new IllegalArgumentException("hold duration must be positive and bounded");
            }
        }
    }

    record Hold(UUID holdId, StructureRef reference, UUID controllerId, HoldReason reason,
                long expiresAtGameTime) {
        public Hold {
            Objects.requireNonNull(holdId, "holdId");
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(controllerId, "controllerId");
            Objects.requireNonNull(reason, "reason");
            if (expiresAtGameTime < 0) throw new IllegalArgumentException("hold expiry cannot be negative");
        }
    }
}
