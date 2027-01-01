package org.academy.internal.common.structure.upgrade.control;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureRef;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public interface OrientationBackendAccess {
    Optional<Body> observe(ServerLevel host, StructureRef reference);

    default Optional<RestState> observeRest(ServerLevel host, StructureRef reference) {
        return observe(host, reference).map(body -> new RestState(body.reference(), body.runtimeId(),
                body.contentRevision(), body.motion().pose(), body.linearVelocity(),
                body.motion().angularVelocity(), body.terrainReady()));
    }

    default Vec3 positionRounding(Body body) {
        return Vec3.ZERO;
    }

    Nearby nearby(ServerLevel host, AABB bounds, int maximumBodies);

    boolean apply(ServerLevel host, Body expected, Vec3 angularVelocity);

    default Optional<LinearBody> observeLinear(ServerLevel host, StructureRef reference) {
        return Optional.empty();
    }

    default boolean applyLinear(ServerLevel host, LinearBody expected, Vec3 linearVelocity) {
        return false;
    }

    default boolean applyMotion(ServerLevel host, LinearBody expected, Vec3 linearVelocity, Vec3 angularVelocity) {
        return expected.body().motion().angularVelocity().equals(angularVelocity) && applyLinear(host, expected, linearVelocity);
    }

    default boolean teleport(ServerLevel host, Body expected, StructurePose destination,
                             Vec3 linearVelocity, Vec3 angularVelocity) {
        return false;
    }

    default void cancelQueuedTranslation(ServerLevel host, StructureRef reference, UUID controlId) {
    }

    record RestState(StructureRef reference, UUID runtimeId, long contentRevision, StructurePose pose,
                     Vec3 linearVelocity, Vec3 angularVelocity, boolean terrainReady) {
        public RestState {
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(runtimeId, "runtimeId");
            Objects.requireNonNull(pose, "pose");
            OrientationTargets.requireFinite(linearVelocity, "linearVelocity");
            OrientationTargets.requireFinite(angularVelocity, "angularVelocity");
            if (contentRevision < 0) throw new IllegalArgumentException("Invalid live content revision");
        }
    }

    record LinearBody(Body body, double mass) {
        public LinearBody {
            Objects.requireNonNull(body, "body");
            if (!Double.isFinite(mass) || mass <= 0) throw new IllegalArgumentException("Invalid aggregate mass");
        }
    }

    record Body(StructureRef reference, UUID runtimeId, long contentRevision, long poseRevision,
                OrientationController.State motion, Vec3 linearVelocity, Vec3 freeAcceleration, List<AABB> localBoxes,
                OrientationTargets.Baselines baselines, boolean terrainReady) {
        public Body {
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(runtimeId, "runtimeId");
            Objects.requireNonNull(motion, "motion");
            Objects.requireNonNull(baselines, "baselines");
            OrientationTargets.requireFinite(linearVelocity, "linearVelocity");
            OrientationTargets.requireFinite(freeAcceleration, "freeAcceleration");
            localBoxes = List.copyOf(localBoxes);
            if (contentRevision < 0 || poseRevision < 0 || localBoxes.isEmpty()
                    || localBoxes.size() > ExtractionPlanner.MAX_LOCAL_BOXES) {
                throw new IllegalArgumentException("Invalid live orientation geometry");
            }
        }

        private static void requireStep(double seconds) {
            if (!Double.isFinite(seconds) || seconds <= 0 || seconds > OrientationController.MAX_SUBSTEP_SECONDS) {
                throw new IllegalArgumentException("Invalid free motion step");
            }
        }

        public boolean sameObservation(@Nullable Body other) {
            return other != null && reference.equals(other.reference) && runtimeId.equals(other.runtimeId)
                    && contentRevision == other.contentRevision && poseRevision == other.poseRevision
                    && motion.equals(other.motion) && linearVelocity.equals(other.linearVelocity)
                    && freeAcceleration.equals(other.freeAcceleration)
                    && terrainReady == other.terrainReady;
        }

        public Vec3 freeStepDisplacement(double seconds) {
            requireStep(seconds);
            return linearVelocity.scale(seconds).add(freeAcceleration.scale(seconds * seconds));
        }

        public double freeStepMargin(double seconds) {
            requireStep(seconds);
            return 0.5 * freeAcceleration.length() * seconds * seconds;
        }
    }

    record Nearby(List<Body> bodies, boolean complete) {
        public Nearby {
            bodies = List.copyOf(bodies);
        }
    }
}
