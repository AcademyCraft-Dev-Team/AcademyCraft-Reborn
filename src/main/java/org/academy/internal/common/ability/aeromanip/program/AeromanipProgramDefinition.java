package org.academy.internal.common.ability.aeromanip.program;

import com.google.gson.JsonObject;
import org.academy.api.common.ability.program.ProgramLimits;
import org.academy.internal.common.ability.program.ProgramStructureMovementNodes;
import org.academy.internal.common.ability.program.ProgramStructureOrientationNodes;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;

import java.util.HashMap;

/**
 * Assembles Aeromanip nodes with the shared program algebra.
 */
public final class AeromanipProgramDefinition {
    private AeromanipProgramDefinition() {
    }

    public static AbilityProgramDefinition create() {
        var category = AeromanipProgramNodeCatalog.AEROMANIP;
        var entryId = BaseAbilityProgramDefinition.entryId(category);
        var entryType = BaseAbilityProgramDefinition.entryType(category);
        var types = new HashMap<>(AeromanipProgramNodeCatalog.INSTANCE.types());
        types.put(entryId, entryType);

        var editor = ProgramEditorNodeCatalog.builder(category)
                .includeCommonNodes()
                .add(
                        entryId,
                        entryType,
                        new JsonObject(),
                        ProgramEditorNodeCatalog.Group.FLOW,
                        "screen.academy.program.node.on_cast",
                        "screen.academy.program.port.",
                        null
                );
        AeromanipProgramNodeCatalog.INSTANCE.types().forEach((id, type) -> {
            var configuration = new JsonObject();
            if (id.equals(AeromanipProgramNodeIds.AIRFLOW_PUSH)
                    || id.equals(AeromanipProgramNodeIds.LAMINAR_CUT)) {
                configuration.addProperty("power", 1.0f);
            }
            if (id.equals(AeromanipProgramNodeIds.CONVERGING_AIRFLOW)) {
                configuration.addProperty("power", 1.0f);
                configuration.addProperty("maximum_targets", 6);
            }
            if (id.equals(AeromanipProgramNodeIds.LAMINAR_CUT)) {
                configuration.addProperty("charge_tier", "instant");
                configuration.addProperty("charge_acceleration", "standard");
                configuration.addProperty("plane_mode", "disabled");
            } else if (id.equals(AeromanipProgramNodeIds.ADIABATIC_COMPRESSION)) {
                configuration.addProperty("duration_seconds", 2);
            } else if (id.equals(AeromanipProgramNodeIds.PLACE_TEMPORARY_JET_NOZZLE)) {
                configuration.addProperty("target_type", "entity");
            } else if (id.equals(AeromanipProgramNodeIds.FIRE_JETS)) {
                configuration.addProperty("duration", 8);
            } else if (id.equals(AeromanipProgramNodeIds.LAUNCH_BLOCK_STRUCTURE)) {
                configuration.addProperty("power", 1.0f);
                configuration.addProperty("radius", 2);
                configuration.addProperty("duration", 8);
                configuration.addProperty("restore_when_settled", true);
            } else if (id.equals(AeromanipProgramNodeIds.STRUCTURE_EXTRACT)
                    || id.equals(AeromanipProgramNodeIds.STRUCTURE_EXTRACT_LEGACY)) {
                configuration.addProperty("radius", 2);
                configuration.addProperty("budget", 0);
            } else if (id.equals(AeromanipProgramNodeIds.STRUCTURE_MOVE)) {
                configuration.addProperty("duration_seconds", 1.0f);
            } else if (id.equals(AeromanipProgramNodeIds.STRUCTURE_LAUNCH)) {
                configuration.addProperty("power", 1.0f);
                configuration.addProperty("duration_seconds", 8.0f);
                configuration.addProperty("restore_when_settled", true);
            }
            var suffix = id.equals(AeromanipProgramNodeIds.STRUCTURE_EXTRACT_LEGACY) ? "extract"
                    : id.getPath().substring(id.getPath().lastIndexOf('/') + 1);
            if (id.equals(AeromanipProgramNodeIds.STRUCTURE_MOVE_GROUP)) {
                configuration = ProgramStructureMovementNodes.defaults();
            } else if ((id.equals(AeromanipProgramNodeIds.STRUCTURE_RESET_ORIENTATION) || id.equals(AeromanipProgramNodeIds.STRUCTURE_RESET_GROUP))) {
                configuration = ProgramStructureOrientationNodes.resetDefaults();
            } else if ((id.equals(AeromanipProgramNodeIds.STRUCTURE_SPIN) || id.equals(AeromanipProgramNodeIds.STRUCTURE_SPIN_GROUP))) {
                configuration = ProgramStructureOrientationNodes.spinDefaults();
            }
            editor.add(
                    id,
                    type,
                    configuration,
                    id.getPath().contains("/target/") || id.getPath().contains("/query/")
                            ? ProgramEditorNodeCatalog.Group.TARGET
                            : ProgramEditorNodeCatalog.Group.ACTION,
                    "screen.academy.program.aeromanip.node." + suffix,
                    "screen.academy.program.port.",
                    !id.equals(AeromanipProgramNodeIds.STRUCTURE_EXTRACT_LEGACY),
                    null
            );
        });
        return new AbilityProgramDefinition(
                category,
                types,
                AeromanipProgramExecutionBridge.categoryExecutors(),
                editor.build(),
                ProgramLimits.DEFAULT
        );
    }
}
