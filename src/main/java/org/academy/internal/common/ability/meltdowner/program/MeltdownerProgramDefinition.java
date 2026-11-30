package org.academy.internal.common.ability.meltdowner.program;

import com.google.gson.JsonObject;
import org.academy.api.common.ability.program.ProgramLimits;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;

import java.util.HashMap;

/**
 * Assembles Meltdowner nodes with the shared program algebra.
 */
public final class MeltdownerProgramDefinition {
    private MeltdownerProgramDefinition() {
    }

    public static AbilityProgramDefinition create() {
        var category = MeltdownerProgramNodeCatalog.MELTDOWNER;
        var entryId = BaseAbilityProgramDefinition.entryId(category);
        var entryType = BaseAbilityProgramDefinition.entryType(category);
        var types = new HashMap<>(MeltdownerProgramNodeCatalog.INSTANCE.types());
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
        MeltdownerProgramNodeCatalog.INSTANCE.types().forEach((id, type) -> {
            var configuration = new JsonObject();
            if (id.equals(MeltdownerProgramNodeIds.SPATIAL_ADDRESS)) {
                configuration.addProperty("address_source", "remote");
            }
            if (id.equals(MeltdownerProgramNodeIds.ELECTRON_BEAM)
                    || id.equals(MeltdownerProgramNodeIds.MINING_BEAM)) {
                configuration.addProperty("power", 1.0f);
                configuration.addProperty("aim_mode", "direction");
            }
            if (id.equals(MeltdownerProgramNodeIds.ELECTRON_FAN)) {
                configuration.addProperty("power", 1.0f);
                configuration.addProperty("beam_count", 5);
                configuration.addProperty("spread_degrees", 12.0f);
                configuration.addProperty("destroy_blocks", true);
            }
            if (id.equals(MeltdownerProgramNodeIds.ELECTRON_BEAM)) {
                configuration.addProperty("destroy_blocks", true);
                configuration.addProperty("destroy_projectiles", false);
            }
            if (id.equals(MeltdownerProgramNodeIds.ATOMIC_JET)) {
                configuration.addProperty("power", 1.0f);
                configuration.addProperty("destroy_blocks", true);
            }
            if (id.equals(MeltdownerProgramNodeIds.DIMENSION_CUT)) configuration.addProperty("power", 1.0f);
            var suffix = id.getPath().substring(id.getPath().lastIndexOf('/') + 1);
            if (id.equals(MeltdownerProgramNodeIds.ENTITY_TRANSFER) || id.equals(MeltdownerProgramNodeIds.BLOCK_TRANSFER)) {
                configuration.addProperty("fetch", false);
                if (id.equals(MeltdownerProgramNodeIds.BLOCK_TRANSFER)) {
                    configuration.addProperty("width", 1);
                    configuration.addProperty("height", 1);
                    configuration.addProperty("depth", 1);
                    configuration.addProperty("rotation", 0);
                }
            }
            editor.add(
                    id,
                    type,
                    configuration,
                    id.getPath().contains("/target/")
                            ? ProgramEditorNodeCatalog.Group.TARGET
                            : ProgramEditorNodeCatalog.Group.ACTION,
                    "screen.academy.program.meltdowner.node." + suffix,
                    "screen.academy.program.port.",
                    null
            );
        });
        return new AbilityProgramDefinition(
                category,
                types,
                MeltdownerProgramExecutionBridge.categoryExecutors(),
                editor.build(),
                ProgramLimits.DEFAULT
        );
    }
}
