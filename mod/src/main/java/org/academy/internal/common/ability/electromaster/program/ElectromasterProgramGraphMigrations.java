package org.academy.internal.common.ability.electromaster.program;

import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.internal.common.ability.program.migrate.ProgramGraphMigrator;

public final class ElectromasterProgramGraphMigrations {
    public static final String LEGACY_MAGNETIC_BLOCK_TARGET =
            "legacy_magnetic_block_target_use_structure_nodes";

    private ElectromasterProgramGraphMigrations() {
    }

    public static ProgramGraphMigrator create() {
        return ProgramGraphMigrator.builder()
                .audit(ProgramGraphMigrator.audit(
                        ElectromasterProgramNodeIds.MAGNETIC_MOVE,
                        node -> blockTarget(node) ? LEGACY_MAGNETIC_BLOCK_TARGET : null))
                .build();
    }

    private static boolean blockTarget(ProgramGraph.Node node) {
        var configuration = node.configuration();
        if (!configuration.isJsonObject()) return false;
        var mode = configuration.getAsJsonObject().get("mode");
        if (mode != null && mode.isJsonPrimitive() && "transfer".equals(mode.getAsString())) return false;
        var targetType = configuration.getAsJsonObject().get("target_type");
        return targetType != null && targetType.isJsonPrimitive()
                && "block".equals(targetType.getAsString());
    }
}
