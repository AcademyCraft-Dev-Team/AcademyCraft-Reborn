package org.academy.internal.common.structure.upgrade;

import org.academy.api.common.structure.upgrade.StructureExtraction;
import org.academy.api.common.structure.upgrade.StructureOperation;
import org.academy.api.common.structure.upgrade.StructureOrientation;

import java.util.Objects;

public final class ScaffoldStructureControls implements StructureExtraction, StructureOrientation {
    @Override
    public StructureOperation.Result<StructureExtraction.CapturePlan> planCapture(
            StructureOperation.ActorContext context, StructureExtraction.CaptureRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("extraction_capture_plan_not_implemented");
    }

    @Override
    public StructureOperation.Result<StructureExtraction.Plan> bindCapture(
            StructureOperation.Context context, StructureExtraction.BindCaptureRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("extraction_capture_bind_not_implemented");
    }

    @Override
    public StructureOperation.Result<StructureExtraction.Plan> plan(
            StructureOperation.Context context, StructureExtraction.PlanRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("extraction_plan_not_implemented");
    }

    @Override
    public StructureOperation.Result<StructureExtraction.Snapshot> begin(
            StructureOperation.Context context, StructureExtraction.BeginRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("extraction_begin_not_implemented");
    }

    @Override
    public StructureOperation.Result<StructureExtraction.Snapshot> status(
            StructureOperation.Context context, StructureExtraction.StatusRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("extraction_status_not_implemented");
    }

    @Override
    public StructureOperation.Result<StructureExtraction.Snapshot> cancel(
            StructureOperation.Context context, StructureExtraction.CancelRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("extraction_cancel_not_implemented");
    }

    @Override
    public StructureOperation.Result<StructureOrientation.Snapshot> rotateTo(
            StructureOperation.Context context, StructureOrientation.RotateRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("orientation_rotate_not_implemented");
    }

    @Override
    public StructureOperation.Result<StructureOrientation.Snapshot> reset(
            StructureOperation.Context context, StructureOrientation.ResetRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("orientation_reset_not_implemented");
    }

    @Override
    public StructureOperation.Result<StructureOrientation.Snapshot> spin(
            StructureOperation.Context context, StructureOrientation.SpinRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("orientation_spin_not_implemented");
    }

    @Override
    public StructureOperation.Result<StructureOrientation.Snapshot> stop(
            StructureOperation.Context context, StructureOrientation.StopRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("orientation_stop_not_implemented");
    }

    @Override
    public StructureOperation.Result<StructureOrientation.Snapshot> status(
            StructureOperation.Context context, StructureOrientation.StatusRequest request) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");

        return StructureOperation.unsupported("orientation_status_not_implemented");
    }
}
