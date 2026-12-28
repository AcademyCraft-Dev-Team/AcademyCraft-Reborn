package org.academy.internal.common.sublevel;

import org.academy.api.common.structure.StructurePose;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public final class SubLevelPoseInterpolation {
    private @Nullable StructurePose previous;
    private @Nullable StructurePose current;
    private @Nullable StructurePose target;

    public void accept(StructurePose pose) {
        Objects.requireNonNull(pose, "pose");
        if (target == null) {
            previous = pose;
            current = pose;
        }
        target = pose;
    }

    public void reset(StructurePose pose) {
        previous = current = target = Objects.requireNonNull(pose, "pose");
    }

    public StructurePose advance() {
        var next = requirePose(target);
        previous = current;
        current = next;
        return next;
    }

    public StructurePose current() {
        return requirePose(current);
    }

    public StructurePose sample(double partialTick) {
        var from = requirePose(previous);
        var to = current();
        if (!Double.isFinite(partialTick)) throw new IllegalArgumentException("Partial tick must be finite");
        double fraction = Math.clamp(partialTick, 0.0, 1.0);
        if (fraction == 0.0) return from;
        if (fraction == 1.0 || from.equals(to)) return to;
        return from.lerp(to, fraction);
    }

    private static StructurePose requirePose(@Nullable StructurePose pose) {
        if (pose == null) throw new IllegalStateException("No SubLevel pose has been received");
        return pose;
    }
}
