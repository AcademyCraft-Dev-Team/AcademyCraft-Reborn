package org.academy.internal.common.ability.darkmatter.program;

import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.internal.common.ability.program.ProgramActionTransaction;

import java.util.Optional;

/**
 * Restricted server-owned environment exposed to Darkmatter programs.
 */
public interface DarkmatterProgramRuntime extends ProgramTargetResolver {
    default ProgramActionTransaction.ProgramAction constructBlock(ProgramBlockPosition position,
            org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile profile) {
        throw new UnsupportedOperationException("Darkmatter construction is unavailable");
    }

    Object caster();

    Optional<Object> lookTarget();

    PhaseState phaseState();

    ProgramActionTransaction.ProgramAction disassembleBlock(
            ProgramBlockPosition block,
            float power
    );

    ProgramActionTransaction.ProgramAction disassembleEntity(
            Object entity,
            float power
    );

    ProgramActionTransaction.ProgramAction darkmatterCut(
            ProgramDirection direction,
            float power
    );

    default ProgramActionTransaction.ProgramAction darkmatterInterference(ProgramDirection direction, int ticks) {
        throw new UnsupportedOperationException("Darkmatter interference is unavailable");
    }

    ProgramActionTransaction.ProgramAction createBeetle(
            ProgramWorldPosition position,
            float power
    );

    record PhaseState(
            double alpha,
            double beta,
            double gamma,
            double matter,
            double capacity
    ) {
    }
}
