package org.academy.addon.common.mentalout.precision;

import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.program.ForwardingProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.internal.common.ability.program.ServerProgramTargetResolver;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeCatalog;

final class PrecisionProgramTargetResolver implements ForwardingProgramTargetResolver {
    private final ServerProgramTargetResolver targets;

    PrecisionProgramTargetResolver(ServerPlayer player) {
        targets = new ServerProgramTargetResolver(player, PrecisionProgramNodeCatalog.CONTROL,
                ProgramFactor.Collection.MAX_MEMBERS);
    }

    @Override
    public ProgramTargetResolver targetResolver() {
        return targets;
    }
}
