package org.academy.internal.common.ability.accelerator.program;

import com.google.gson.JsonObject;
import org.academy.api.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.academy.api.common.ability.program.ProgramCatalogs;
import org.academy.api.common.ability.program.ProgramLimits;
import org.academy.internal.common.ability.accelerator.skills.lv2.KineticEnergyApplied;
import org.academy.internal.common.ability.program.ProgramStructureMovementNodes;
import org.academy.internal.common.ability.program.ProgramStructureOrientationNodes;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;

import java.util.HashMap;

public final class AcceleratorProgramDefinition {
    private AcceleratorProgramDefinition() {
    }

    public static AbilityProgramDefinition create() {
        var category = AcceleratorProgramNodeCatalog.ACCELERATOR;
        var entryId = BaseAbilityProgramDefinition.entryId(category);
        var entryType = BaseAbilityProgramDefinition.entryType(category);
        var types = new HashMap<>(AcceleratorProgramNodeCatalog.INSTANCE.types());
        types.put(entryId, entryType);

        var editor = ProgramEditorNodeCatalog.builder(category)
                .includeCommonNodes()
                .add(
                        entryId,
                        entryType,
                        new JsonObject(),
                        ProgramCatalogs.Group.FLOW,
                        "screen.academy.program.node.on_cast",
                        "screen.academy.program.port.",
                        null
                );
        AcceleratorProgramNodeCatalog.INSTANCE.types().forEach((id, type) -> {
            var configuration = new JsonObject();
            if (id.equals(AcceleratorProgramNodeIds.DISPLACE_TARGET)
                    || id.equals(AcceleratorProgramNodeIds.STRUCTURE_LAUNCH)) {
                configuration.addProperty(
                        "strength", AcceleratorProgramStrength.STANDARD.wireId());
            } else if (id.equals(AcceleratorProgramNodeIds.REWRITE_MOTION)
                    || id.equals(AcceleratorProgramNodeIds.WING_SWEEP) || id.equals(AcceleratorProgramNodeIds.WING_DASH)) {
                configuration.addProperty("power", 1.0f);
            } else if (id.equals(AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE)) {
                configuration.addProperty("power", 1.0f);
                configuration.addProperty("destroy_blocks", false);
                configuration.addProperty("radius", KineticEnergyApplied.DEFAULT_PROGRAM_RADIUS);
                configuration.addProperty("directed", false);
            } else if (id.equals(AcceleratorProgramNodeIds.STRUCTURE_EXTRACT)) {
                configuration.addProperty("tier", 1);
                configuration.addProperty("budget", 0);
            } else if (id.equals(AcceleratorProgramNodeIds.STRUCTURE_MOVE)) {
                configuration.addProperty("duration_seconds", 1.0f);
            }
            var suffix = id.getPath().substring(id.getPath().lastIndexOf('/') + 1);
            if (id.equals(AcceleratorProgramNodeIds.STRUCTURE_MOVE_GROUP)) {
                configuration = ProgramStructureMovementNodes.defaults();
            } else if ((id.equals(AcceleratorProgramNodeIds.STRUCTURE_RESET_ORIENTATION) || id.equals(AcceleratorProgramNodeIds.STRUCTURE_RESET_GROUP))) {
                configuration = ProgramStructureOrientationNodes.resetDefaults();
            } else if ((id.equals(AcceleratorProgramNodeIds.STRUCTURE_SPIN) || id.equals(AcceleratorProgramNodeIds.STRUCTURE_SPIN_GROUP))) {
                configuration = ProgramStructureOrientationNodes.spinDefaults();
            }
            editor.add(
                    id,
                    type,
                    configuration,
                    id.getPath().contains("/target/")
                            ? ProgramCatalogs.Group.TARGET
                            : id.getPath().contains("/logic/")
                            ? ProgramCatalogs.Group.LOGIC
                            : ProgramCatalogs.Group.ACTION,
                    "screen.academy.program.accelerator.node." + suffix,
                    "screen.academy.program.port.",
                    null
            );
        });
        return new AbilityProgramDefinition(
                category,
                types,
                AcceleratorProgramExecutionBridge.categoryExecutors(),
                editor.build(),
                ProgramLimits.DEFAULT
        );
    }
}
