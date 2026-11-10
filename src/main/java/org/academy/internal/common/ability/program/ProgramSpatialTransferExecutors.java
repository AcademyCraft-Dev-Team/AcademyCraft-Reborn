package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.ProgramNodeStep;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;

import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** One asynchronous operation per flow node. VM cancellation releases its pending preparation. */
public final class ProgramSpatialTransferExecutors {
    private ProgramSpatialTransferExecutors() {}

    public static ProgramNodeStep run(ProgramVmContext context,
            Function<BooleanSupplier, SpatialTransferOperations.Handle> prepare) {
        var frame = context.attachment(ProgramExecutionFrame.class).orElseThrow();
        if (frame.transaction().settlementMode() != ProgramActionTransaction.SettlementMode.SEQUENTIAL) {
            throw new IllegalStateException("Spatial operations require sequential server execution");
        }
        var key = "spatial_transfer:" + context.nodeId();
        var handle = context.executorState(key).map(SpatialTransferOperations.Handle.class::cast).orElse(null);
        try {
            if (handle == null) {
                var prepared = new SpatialTransferOperations.Handle[1];
                frame.stage(context, () -> {
                    prepared[0] = prepare.apply(() -> frame.transaction().state() == ProgramActionTransaction.State.OPEN);
                    if (prepared[0] == null) throw new IllegalStateException("Spatial operation admission failed");
                    return prepared[0]::cancel;
                });
                handle = prepared[0];
                context.setExecutorState(key, handle);
            }
            switch (handle.status()) {
                case LOADING, CHARGING -> { return ProgramNodeStep.retry(1); }
                case READY -> {
                    if (!handle.commit()) throw new IllegalStateException("Spatial operation failed: " + handle.detail());
                }
                case TRANSFERRED -> { }
                case SELECTING -> throw new IllegalStateException("Spatial source is ambiguous, provide an entity reference");
                default -> throw new IllegalStateException("Spatial operation failed: " + handle.detail());
            }
            context.removeExecutorState(key);
            return ProgramNodeStep.next("flow");
        } catch (RuntimeException failure) {
            context.removeExecutorState(key);
            if (handle != null) handle.cancel();
            throw failure;
        }
    }
}
