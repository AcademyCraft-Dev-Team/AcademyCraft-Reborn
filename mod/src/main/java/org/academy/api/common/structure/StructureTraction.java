package org.academy.api.common.structure;

import net.minecraft.world.entity.Entity;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiPredicate;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructureTraction {
    private StructureTraction() {
    }

    public static Acquisition tryAcquire(Entity actor, UUID controllerId, StructureHit hit,
                                         Settings settings, BiPredicate<Entity, StructureHandle> permission) {
        return STRUCTURES.controls().tryAcquire(actor, controllerId, hit, settings, permission);
    }

    public enum Status {
        ACTIVE, OCCUPIED, NOT_AVAILABLE, NOT_VISIBLE, OUT_OF_RANGE, OUT_OF_BOUNDS,
        TOO_HEAVY, DENIED, INVALID_TARGET, CLOSED
    }

    public record Settings(double maxRange, double maxMass, double stiffness, double damping,
                           double maxForce, int leaseTicks) {
        public Settings {
            positive(maxRange, StructureQueries.MAX_RAY_LENGTH, "maxRange");
            positive(maxMass, 10_000, "maxMass");
            positive(stiffness, StructurePhysicsControl.MAX_GAIN, "stiffness");
            if (!Double.isFinite(damping) || damping < 0 || damping > StructurePhysicsControl.MAX_GAIN) {
                throw new IllegalArgumentException("damping must be finite and in [0, MAX_GAIN]");
            }
            positive(maxForce, StructurePhysicsControl.MAX_FORCE, "maxForce");
            if (leaseTicks < 1 || leaseTicks > 20) {
                throw new IllegalArgumentException("Traction lease must last 1 through 20 server ticks");
            }
        }

        private static void positive(double value, double maximum, String name) {
            if (!Double.isFinite(value) || value <= 0 || value > maximum) {
                throw new IllegalArgumentException(name + " must be finite and in (0, " + maximum + "]");
            }
        }
    }

    public record Acquisition(Status status, Optional<StructureTractionSession> session) {
        public Acquisition {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(session, "session");
            if ((status == Status.ACTIVE) != session.isPresent()) {
                throw new IllegalArgumentException("Only active traction acquisitions carry a session");
            }
        }
    }
}
