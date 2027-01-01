package org.academy.api.common.structure;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;
import java.util.Optional;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructureDynamics {
    private StructureDynamics() {
    }

    public static Optional<State> motion(ServerLevel host, StructureRef reference) {
        return STRUCTURES.world().motion(host, reference);
    }

    public record State(StructurePose pose, Vec3 linearVelocity, Vec3 angularVelocity,
                        Vec3 localCenterOfMass, double mass) {
        public State {
            Objects.requireNonNull(pose, "pose");
            finite(linearVelocity);
            finite(angularVelocity);
            finite(localCenterOfMass);
            if (!Double.isFinite(mass) || mass <= 0) throw new IllegalArgumentException("Invalid body mass");
        }

        public static State from(StructureMotionState motion) {
            return new State(motion.pose(), motion.linearVelocity(), motion.angularVelocity(),
                    motion.localCenterOfMass(), motion.mass());
        }

        private static void finite(Vec3 vector) {
            Objects.requireNonNull(vector, "vector");
            if (!Double.isFinite(vector.x) || !Double.isFinite(vector.y) || !Double.isFinite(vector.z)) {
                throw new IllegalArgumentException("Invalid body vector");
            }
        }
    }
}
