package org.academy.api.common.ability.program;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.academy.api.common.ability.program.ProgramStructureOrientationRuntime.*;

public interface ProgramStructureGroupRuntime {

    default Optional<ProgramVector> defaultStructureDisplacement() {
        return Optional.empty();
    }

    default Operation moveStructures(List<ProgramStructureReference> structures, ProgramStructureMoveRequest request) {
        return Operation.unavailable("structure_group_movement_unavailable");
    }

    default Operation rotateStructures(List<ProgramStructureReference> structures, ProgramStructurePose pose) {
        return Operation.unavailable("structure_groups_unavailable");
    }

    default Operation resetStructures(List<ProgramStructureReference> structures, ResetRequest request) {
        return Operation.unavailable("structure_groups_unavailable");
    }

    default Operation spinStructures(List<ProgramStructureReference> structures, SpinRequest request) {
        return Operation.unavailable("structure_groups_unavailable");
    }

    default Operation structureGroupStatus(UUID receipt) {
        return Operation.unavailable("structure_groups_unavailable");
    }

    default void closeStructureGroups() {
    }
}
