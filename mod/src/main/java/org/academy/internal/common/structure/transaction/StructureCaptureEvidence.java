package org.academy.internal.common.structure.transaction;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import org.academy.api.common.structure.StructureCaptureRequest;
import org.academy.api.common.structure.StructureRef;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record StructureCaptureEvidence(Identifier hostDimension, StructureRef target,
                                       StructureCaptureRequest request, List<Cell> cells,
                                       UUID runtimeId, long contentRevision) {
    public StructureCaptureEvidence {
        Objects.requireNonNull(hostDimension, "hostDimension");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(runtimeId, "runtimeId");
        cells = List.copyOf(cells);
        if (!target.dimension().equals(hostDimension) || cells.isEmpty()
                || cells.size() > StructureCaptureRequest.MAXIMUM_BLOCKS || contentRevision < 0) {
            throw new IllegalArgumentException("Invalid completed capture evidence");
        }
    }

    public boolean matches(Identifier host, StructureRef reference, StructureCaptureRequest previewRequest) {
        return hostDimension.equals(host) && target.equals(reference) && request == previewRequest
                && request.physical();
    }

    public record Cell(BlockPos position, String state, String payloadDigest) {
        public Cell(BlockPos position, String state) {
            this(position, state, "");
        }

        public Cell {
            Objects.requireNonNull(payloadDigest, "payloadDigest");
            if (!payloadDigest.isEmpty() && !payloadDigest.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Invalid payload digest");
            position = Objects.requireNonNull(position, "position").immutable();
            Objects.requireNonNull(state, "state");
        }
    }
}
