package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.structure.*;

public final class ProgramStructureControlChecks {
    private ProgramStructureControlChecks() {}
    public static ProgramStructureOperationResult inspect(ServerPlayer player, ProgramStructureControl control, ProgramReach reach) {
        var handle = StructureSpaces.resolve(player.serverLevel().getServer(), control.reference()).orElse(null);
        if (handle == null || handle.lifecycle() != StructureLifecycle.ACTIVE
                || !handle.runtimeId().equals(control.structureRuntimeId())
                || !player.serverLevel().dimension().location().equals(control.reference().dimension())) {
            return ProgramStructureOperationResult.rejected("structure_unavailable");
        }
        if (!StructureDirectControl.matches(control.reference(), player.getUUID(), control.controlId(), control.structureRuntimeId())) {
            return ProgramStructureOperationResult.rejected("control_lease_lost");
        }
        var motion = StructureDynamics.motion(player.serverLevel(), control.reference()).orElse(null);
        if (motion == null || !reach.permitsPoint(player.serverLevel(), motion.pose().localToWorldPoint(motion.localCenterOfMass()))) {
            return ProgramStructureOperationResult.rejected("structure_out_of_range");
        }
        return ProgramStructureOperationResult.completed("control_active");
    }
}
