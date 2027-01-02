package org.academy.api.common.ability.program;

public interface ProgramStructureControlRuntime {

    default void closeStructureControls() {
    }

    default ProgramStructureOperationResult finishStructureMovement(ProgramStructureControl control) {
        return ProgramStructureOperationResult.completed("movement_window_completed");
    }

    default ProgramStructureOperationResult structureControlStatus(ProgramStructureControl control) {
        return ProgramStructureOperationResult.unavailable("structure_control_status_unavailable");
    }
}
