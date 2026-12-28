package org.academy.internal.common.ability.darkmatter.program;

import net.minecraft.core.Direction;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.common.ability.darkmatter.DarkmatterLiquid;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.jspecify.annotations.NonNull;

import java.util.Optional;

/**
 * Restricted server-owned environment exposed to Darkmatter programs.
 */
public interface DarkmatterProgramRuntime extends ProgramTargetResolver {
    default ProgramActionTransaction.ProgramAction constructBlock(ProgramBlockPosition position,
            DarkmatterBlockProfile profile) {
        throw new UnsupportedOperationException("Darkmatter construction is unavailable");
    }

    default ProgramActionTransaction.ProgramAction constructLiquid(ProgramBlockPosition position, DarkmatterLiquid liquid) {
        throw new UnsupportedOperationException("Darkmatter liquid construction is unavailable");
    }

    default ProgramActionTransaction.ProgramAction constructBlock(ProgramBlockPosition position,
            DarkmatterBlockProfile profile, Direction face) {
        throw new UnsupportedOperationException("Directional darkmatter construction is unavailable");
    }

    @NonNull Object caster();

    @NonNull Optional<Object> lookTarget();

    PhaseState phaseState();

    ProgramActionTransaction.ProgramAction disassemble(
            ProgramFactor.Collection targets,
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
