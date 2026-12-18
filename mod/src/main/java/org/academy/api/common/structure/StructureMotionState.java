package org.academy.api.common.structure;

import net.minecraft.world.phys.Vec3;

import java.util.Objects;

public record StructureMotionState(StructurePose pose, Vec3 linearVelocity, Vec3 angularVelocity,
                                   Vec3 localCenterOfMass, double mass, boolean sleeping,
                                   long contentRevision, long geometryEpoch) {
    public StructureMotionState {
        Objects.requireNonNull(pose, "pose");
        requireFinite(linearVelocity, "linearVelocity");
        requireFinite(angularVelocity, "angularVelocity");
        requireFinite(localCenterOfMass, "localCenterOfMass");
        if (!Double.isFinite(mass) || mass <= 0) {
            throw new IllegalArgumentException("Structure motion mass must be finite and positive");
        }
        if (contentRevision < 0 || geometryEpoch < 0) {
            throw new IllegalArgumentException("Structure motion revisions must be nonnegative");
        }
    }

    private static void requireFinite(Vec3 value, String name) {
        Objects.requireNonNull(value, name);
        if (!Double.isFinite(value.x) || !Double.isFinite(value.y) || !Double.isFinite(value.z)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }
}
