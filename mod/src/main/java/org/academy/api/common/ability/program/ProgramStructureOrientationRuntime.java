package org.academy.api.common.ability.program;

import org.academy.api.common.structure.upgrade.StructureOrientation;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

public interface ProgramStructureOrientationRuntime {

    default Operation rotateOrientation(ProgramStructureControl control, @Nullable ProgramStructurePose pose) {
        Objects.requireNonNull(control, "control");
        return Operation.unavailable("structure_orientation_unavailable");
    }

    default Operation resetOrientation(ProgramStructureControl control, ResetRequest request) {
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(request, "request");
        return Operation.unavailable("structure_orientation_unavailable");
    }

    default Operation spinStructure(ProgramStructureControl control, SpinRequest request) {
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(request, "request");
        return Operation.unavailable("structure_orientation_unavailable");
    }

    default Operation orientationStatus(ProgramStructureControl control, UUID operationId) {
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(operationId, "operationId");
        return Operation.unavailable("structure_orientation_unavailable");
    }

    default void closeOrientationCommands() {
    }

    record ResetRequest(StructureOrientation.ResetMode mode,
                        StructureOrientation.MissingBaselinePolicy missingBaselinePolicy,
                        int timeoutTicks) {
        public ResetRequest {
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(missingBaselinePolicy, "missingBaselinePolicy");
            requireDuration(timeoutTicks);
        }
    }

    record SpinRequest(ProgramDirection axis, StructureOrientation.AxisFrame frame,
                       double angularSpeed, int durationTicks, StructureOrientation.StopMode finishMode) {
        public SpinRequest {
            Objects.requireNonNull(axis, "axis");
            Objects.requireNonNull(frame, "frame");
            Objects.requireNonNull(finishMode, "finishMode");

            if (!Double.isFinite(axis.x()) || !Double.isFinite(axis.y()) || !Double.isFinite(axis.z())
                    || Math.max(Math.abs(axis.x()), Math.max(Math.abs(axis.y()), Math.abs(axis.z()))) == 0.0) {
                throw new IllegalArgumentException("Spin axis must be finite and nonzero");
            }
            if (!Double.isFinite(angularSpeed) || angularSpeed == 0.0
                    || Math.abs(angularSpeed) > StructureOrientation.MAX_ANGULAR_SPEED) {
                throw new IllegalArgumentException("Spin speed is outside the angular budget");
            }
            requireDuration(durationTicks);
        }
    }

    record Operation(ProgramStructureOperationResult result, @Nullable UUID operationId) {
        public Operation {
            Objects.requireNonNull(result, "result");
            if (result.status() == ProgramStructureOperationResult.Status.PENDING && operationId == null) {
                throw new IllegalArgumentException("A pending orientation command requires an operation ID");
            }
        }

        public static Operation pending(UUID operationId, String detail) {
            return new Operation(ProgramStructureOperationResult.pending(detail),
                    Objects.requireNonNull(operationId, "operationId"));
        }

        public static Operation completed(String detail) {
            return new Operation(ProgramStructureOperationResult.completed(detail), null);
        }

        public static Operation rejected(String detail) {
            return new Operation(ProgramStructureOperationResult.rejected(detail), null);
        }

        public static Operation blocked(String detail) {
            return rejected("orientation_blocked:" + Objects.requireNonNull(detail, "detail"));
        }

        public static Operation unavailable(String detail) {
            return new Operation(ProgramStructureOperationResult.unavailable(detail), null);
        }

        public static Operation fromLegacy(ProgramStructureOperationResult result) {
            Objects.requireNonNull(result, "result");
            return result.status() == ProgramStructureOperationResult.Status.PENDING
                    ? rejected("orientation_receipt_missing") : new Operation(result, null);
        }
    }

    private static void requireDuration(int ticks) {
        if (ticks <= 0 || ticks > StructureOrientation.MAX_DURATION_TICKS) {
            throw new IllegalArgumentException("Orientation duration is outside the tick budget");
        }
    }
}
