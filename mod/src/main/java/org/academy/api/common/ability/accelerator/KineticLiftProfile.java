package org.academy.api.common.ability.accelerator;

import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructureMotionState;
import org.academy.api.common.structure.StructurePose;

public interface KineticLiftProfile {

    LiftTarget planTarget(int selectionTier, SourceBaseline source);

    LiftMeasurement measureCompletion(LiftTarget target, StructureMotionState observation,
                                      double heightToleranceBlocks);

    long hoverDeadline(long firstReachedServerTick);

    record SourceBaseline(StructurePose sourceGridPose, Vec3 sourceLocalCenterOfMass) {
    }

    record LiftTarget(int selectionTier, double requestedHeightBlocks,
                      Vec3 sourceWorldCenterOfMass, Vec3 targetWorldCenterOfMass) {
    }

    record LiftMeasurement(Vec3 actualWorldCenterOfMass, double actualRiseBlocks,
                           double heightErrorBlocks, boolean reached) {
    }
}
