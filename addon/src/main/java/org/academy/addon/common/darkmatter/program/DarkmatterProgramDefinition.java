package org.academy.addon.common.darkmatter.program;

import com.google.gson.JsonObject;
import org.academy.addon.AddonFactorNodes;
import org.academy.api.common.ability.program.ProgramCatalogs;
import org.academy.api.common.ability.program.ProgramLimits;

import java.util.HashMap;

import static org.academy.AcademyServices.PROGRAM_CATALOGS;
import static org.academy.AcademyServices.PROGRAM_RUNTIME;

public final class DarkmatterProgramDefinition {
    private DarkmatterProgramDefinition() {
    }

    public static ProgramCatalogs.Definition create() {
        var category = DarkmatterProgramNodeCatalog.DARKMATTER;
        var entryId = PROGRAM_RUNTIME.entryId(category);
        var entryType = PROGRAM_RUNTIME.entryType(category);
        var types = new HashMap<>(DarkmatterProgramNodeCatalog.INSTANCE.types());
        types.put(entryId, entryType);

        var editor = PROGRAM_CATALOGS.builder(category)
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
        DarkmatterProgramNodeCatalog.INSTANCE.types().forEach((id, type) -> {
            var configuration = new JsonObject();
            if (id.equals(DarkmatterProgramNodeIds.DISASSEMBLE)
                    || id.equals(DarkmatterProgramNodeIds.DARKMATTER_CUT)
                    || id.equals(DarkmatterProgramNodeIds.CREATE_BEETLE)) {
                configuration.addProperty("power", 1.0f);
            } else if (id.equals(DarkmatterProgramNodeIds.DARKMATTER_INTERFERENCE)) {
                configuration.addProperty("duration_seconds", 2);
            }
            var suffix = id.getPath().substring(id.getPath().lastIndexOf('/') + 1);
            editor.add(
                    id,
                    type,
                    configuration,
                    id.getPath().contains("/target/") || id.getPath().contains("/query/")
                            ? ProgramCatalogs.Group.TARGET
                            : ProgramCatalogs.Group.ACTION,
                    "screen.academy.program.darkmatter.node." + suffix,
                    "screen.academy.program.port.",
                    null
            );
        });
        return PROGRAM_CATALOGS.define(
                category,
                types,
                AddonFactorNodes.include(category, types, editor, DarkmatterProgramExecutionBridge.categoryExecutors()),
                editor.build(),
                ProgramLimits.DEFAULT
        );
    }
}
