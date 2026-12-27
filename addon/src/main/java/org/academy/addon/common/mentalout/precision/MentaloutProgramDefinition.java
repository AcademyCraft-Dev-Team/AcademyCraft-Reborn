package org.academy.addon.common.mentalout.precision;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import org.academy.addon.AddonFactorNodes;
import org.academy.api.common.ability.program.ProgramCatalogs;
import org.academy.api.common.ability.program.ProgramLimits;
import org.academy.api.common.ability.program.migration.PrecisionProgramAliases;
import org.academy.api.common.ability.program.precision.PrecisionGraph;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeIds;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Locale;

import static org.academy.AcademyServices.PROGRAM_CATALOGS;

public final class MentaloutProgramDefinition {
    private MentaloutProgramDefinition() {
    }

    public static ProgramCatalogs.Definition create() {
        var editor = PROGRAM_CATALOGS.builder(PrecisionProgramNodeCatalog.CONTROL)
                .includeCommonNodes();
        PrecisionProgramNodeCatalog.INSTANCE.types().forEach((id, type) -> {
            var kind = PrecisionProgramNodeIds.kind(id);
            var configuration = new JsonObject();
            if (kind != null) configuration.addProperty("parameter", kind.defaultParameter());
            var suffix = kind == null
                    ? id.getPath().substring(id.getPath().lastIndexOf('/') + 1)
                    : kind.name().toLowerCase(Locale.ROOT);
            editor.add(
                    id,
                    type,
                    configuration,
                    group(id, kind),
                    "screen.academy.precision_operation.node." + suffix,
                    id.equals(PrecisionProgramNodeIds.FILTER_MENTAL_IMMUNITY)
                            ? "screen.academy.program.port." : "screen.academy.precision_operation.port.",
                    kind == null || !PrecisionProgramAliases.isLegacyAlias(kind),
                    kind
            );
        });
        var types = new HashMap<>(PrecisionProgramNodeCatalog.INSTANCE.types());
        return PROGRAM_CATALOGS.define(
                PrecisionProgramNodeCatalog.CONTROL,
                types,
                AddonFactorNodes.include(PrecisionProgramNodeCatalog.CONTROL, types, editor, PrecisionProgramExecutionBridge.categoryExecutors()),
                editor.build(),
                ProgramLimits.DEFAULT
        );
    }

    private static ProgramCatalogs.Group group(
            ResourceLocation id,
            PrecisionGraph.@Nullable NodeKind kind
    ) {
        if (id.equals(PrecisionProgramNodeIds.ON_CAST)) return ProgramCatalogs.Group.FLOW;
        if (id.equals(PrecisionProgramNodeIds.FILTER_MENTAL_IMMUNITY)) return ProgramCatalogs.Group.FILTER;
        if (id.equals(PrecisionProgramNodeIds.COORDINATED_EMPOWER)
                || id.equals(PrecisionProgramNodeIds.WIDE_AREA_EMPOWER)) return ProgramCatalogs.Group.ACTION;
        if (kind == null) return ProgramCatalogs.Group.VALUE;
        if (kind == PrecisionGraph.NodeKind.SIGHT_POSITION
                || kind == PrecisionGraph.NodeKind.ENTITY_POSITION
                || kind == PrecisionGraph.NodeKind.DIRECTION_BETWEEN
                || kind == PrecisionGraph.NodeKind.POSITION_OFFSET) {
            return ProgramCatalogs.Group.TARGET;
        }
        return switch (kind.group()) {
            case TARGET -> ProgramCatalogs.Group.TARGET;
            case COLLECTION -> ProgramCatalogs.Group.COLLECTION;
            case FILTER -> ProgramCatalogs.Group.FILTER;
            case MENTAL_ACTION, CONTROL_ACTION -> ProgramCatalogs.Group.ACTION;
        };
    }
}
