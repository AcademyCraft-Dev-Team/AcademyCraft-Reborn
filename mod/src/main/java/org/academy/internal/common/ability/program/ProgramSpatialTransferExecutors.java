package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.ProgramActionFailure;
import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.academy.api.common.ability.program.ProgramNodeStep;
import org.academy.api.common.ability.program.ProgramVmDiagnostic;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Function;

public final class ProgramSpatialTransferExecutors {
    private ProgramSpatialTransferExecutors() {
    }

    public static ProgramNodeStep run(ProgramVmContext context,
                                      Function<BooleanSupplier, SpatialTransferOperations.@Nullable Handle> prepare) {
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
                    if (prepared[0] == null) {
                        throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_REJECTED, "spatial_admission_failed");
                    }
                    return prepared[0]::cancel;
                });
                handle = prepared[0];
                context.setExecutorState(key, handle);
            }
            switch (handle.status()) {
                case LOADING, CHARGING -> {
                    return ProgramNodeStep.retry(1);
                }
                case READY -> {
                    if (!handle.commit()) throw failure(handle.detail());
                }
                case TRANSFERRED -> {
                }
                case SELECTING -> throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_INPUT_CONFLICT,
                        "entity", "select_target");
                default -> throw failure(handle.detail());
            }
            context.removeExecutorState(key);
            return ProgramNodeStep.next("flow");
        } catch (RuntimeException failure) {
            context.removeExecutorState(key);
            if (handle != null) handle.cancel();
            throw failure;
        }
    }

    private static ProgramActionFailure failure(String detail) {
        return switch (detail) {
            case "blocked" ->
                    new ProgramActionFailure(ProgramVmDiagnostic.DESTINATION_BLOCKED, "target_position", detail);
            case "insufficient_cp" -> new ProgramActionFailure(ProgramVmDiagnostic.INSUFFICIENT_CP, detail);
            case "target_left", "target_stale", "source_empty" ->
                    new ProgramActionFailure(ProgramVmDiagnostic.TARGET_INVALID, "source_position", detail);
            case "denied" -> new ProgramActionFailure(ProgramVmDiagnostic.TARGET_PROTECTED, detail);
            default -> new ProgramActionFailure(ProgramVmDiagnostic.ACTION_REJECTED, detail);
        };
    }
}
