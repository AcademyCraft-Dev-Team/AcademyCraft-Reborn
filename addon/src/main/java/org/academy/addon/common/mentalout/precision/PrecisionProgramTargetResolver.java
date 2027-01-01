package org.academy.addon.common.mentalout.precision;

import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.program.ForwardingProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramRuntime.Targets;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeCatalog;

import static org.academy.AcademyServices.PROGRAM_RUNTIME;

final class PrecisionProgramTargetResolver implements ForwardingProgramTargetResolver {
    private final Targets targets;

    PrecisionProgramTargetResolver(ServerPlayer player) {
        targets = PROGRAM_RUNTIME.targets(player, PrecisionProgramNodeCatalog.CONTROL,
                ProgramFactor.Collection.MAX_MEMBERS);
    }

    @Override
    public ProgramTargetResolver targetResolver() {
        return targets;
    }
}
