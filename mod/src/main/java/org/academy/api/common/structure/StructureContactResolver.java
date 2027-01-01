package org.academy.api.common.structure;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StructureContactResolver {
    List<Candidate> broadPhase(Level host, Entity entity, Vec3 requestedMovement, Limits limits);

    ContactFrame narrowPhase(Level host, Entity entity, Vec3 requestedMovement,
                             List<Candidate> candidates, Limits limits);

    CarryResult applyCarry(ServerLevel host, Entity entity, ContactFrame frame, Limits limits);

    void clear(Level host, UUID entityId);

    record Limits(int candidateStructures, int shapePairs, int iterations, double maxCorrection) {
    }

    record Candidate(StructureRef reference, long geometryVersion, long poseVersion,
                     StructurePose previousPose, StructurePose currentPose,
                     List<AABB> localCollisionBoxes, AABB sweptBounds) {
    }

    record Contact(StructureRef reference, long geometryVersion, long poseVersion,
                   Vec3 localAnchor, Vec3 worldPoint, Vec3 worldNormal,
                   double penetration, double timeOfImpact) {
    }

    record ContactFrame(UUID entityId, long simulationTick, List<Contact> contacts,
                        Vec3 resolvedMovement, Vec3 supportMovement,
                        Optional<Contact> support, boolean budgetExhausted) {
    }

    record CarryResult(Vec3 appliedMovement, boolean grounded, boolean rejected) {
    }
}
