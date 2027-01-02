package org.academy.addon.common.darkmatter.program;

import net.minecraft.core.Direction;
import org.academy.addon.common.darkmatter.DarkmatterBlockProfile;
import org.academy.addon.common.darkmatter.DarkmatterLiquid;
import org.academy.api.common.ability.program.*;

import java.util.Optional;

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

    Object caster();

    Optional<Object> lookTarget();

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
