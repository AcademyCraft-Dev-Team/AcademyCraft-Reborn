package org.academy.internal.common.ability.accelerator.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructureBlockData;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureWriteResult;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.structure.transaction.CaptureTarget;
import org.academy.internal.common.structure.upgrade.control.OrientationBackendAccess;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** A single inventory block materialized directly in the selected physics backend. */
public record VectorDeliveryBody(ServerLevel level, CaptureTarget backend, StructureRef reference,
                                 OrientationBackendAccess motion, UUID epoch, long revision, StructureBlockData payload) {
    public static VectorDeliveryBody spawn(ServerLevel level, Vec3 center, BlockState state) {
        var seed = BlockPos.containing(center);
        var backend = StructureBackendRouter.captureTarget(level, true)
                .orElseThrow(() -> new IllegalStateException("Vector delivery physics backend is unavailable"));
        if (!backend.canSeed(level, seed, state)) throw new IllegalArgumentException("Block has no physical body");
        var ref = backend.allocate(level, seed, BlockPos.ZERO, state)
                .orElseThrow(() -> new IllegalStateException(backend.allocationFailureDetail()));
        boolean published = false;
        try {
            // Sable seeds the first cell at allocation; the native plot starts empty.
            if (backend.readCell(ref, BlockPos.ZERO).filter(state::equals).isEmpty()
                    && backend.writeCell(ref, BlockPos.ZERO, state) != StructureWriteResult.APPLIED) {
                throw new IllegalStateException("Cannot write the vector delivery block");
            }
            if (!backend.finalizeTarget(ref, seed, List.of(seed))) throw new IllegalStateException("Cannot create physical block");
            var access = StructureBackendRouter.orientationAccess(level, ref)
                    .orElseThrow(() -> new IllegalStateException("Vector delivery motion adapter is unavailable"));
            var initial = access.observe(level, ref)
                    .orElseThrow(() -> new IllegalStateException("Vector delivery body is missing active collision geometry"));
            var payload = backend.readData(ref, BlockPos.ZERO).filter(cell -> cell.state().equals(state))
                    .orElseThrow(() -> new IllegalStateException("Vector delivery block payload is unavailable"));
            var body = new VectorDeliveryBody(level, backend, ref, access, initial.runtimeId(), initial.contentRevision(), payload);
            if (!body.move(center)) throw new IllegalStateException("Cannot position the vector delivery block");
            published = true;
            return body;
        } finally {
            if (!published) backend.releaseEmpty(ref);
        }
    }

    private boolean move(Vec3 center) {
        var observed = current().orElse(null);
        return observed != null && motion.teleport(level, observed, pose(center), Vec3.ZERO, Vec3.ZERO);
    }

    public Optional<Vec3> center() {
        return current().map(body -> body.motion().pose().localToWorldPoint(new Vec3(0.5, 0.5, 0.5)));
    }

    public boolean steer(Vec3 displacement) {
        var observed = motion.observeLinear(level, reference)
                .filter(body -> matches(body.body())).orElse(null);
        if (observed == null) return false;
        // The backend integrates in seconds and sends normal motion snapshots to remote clients.
        var velocity = displacement.scale(20).subtract(observed.body().freeAcceleration().scale(0.025));
        return motion.applyMotion(level, observed, velocity, Vec3.ZERO);
    }

    public static StructurePose pose(Vec3 center) {
        return StructurePose.identity(center.subtract(0.5, 0.5, 0.5));
    }

    /** Mining, editing or replacing the body invalidates the reservation; never also refund it. */
    public boolean retire() {
        return current().isPresent() && backend.readData(reference, BlockPos.ZERO).filter(payload::equals).isPresent()
                && backend.releaseEmpty(reference);
    }

    private Optional<OrientationBackendAccess.Body> current() {
        return motion.observe(level, reference).filter(this::matches);
    }

    private boolean matches(OrientationBackendAccess.Body body) {
        return epoch.equals(body.runtimeId()) && revision == body.contentRevision();
    }
}
