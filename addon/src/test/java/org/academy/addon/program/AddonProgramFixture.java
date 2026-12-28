package org.academy.addon.program;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.api.common.ability.program.compile.ProgramCompileResult;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.api.common.ability.program.registry.ProgramNodeLookup;

import java.util.LinkedHashMap;

import static org.academy.AcademyServices.PROGRAM_CATALOGS;
import static org.academy.AcademyServices.PROGRAM_RUNTIME;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class AddonProgramFixture {
    private AddonProgramFixture() {}

    public static ProgramCatalogs.Entry assertEntry(ProgramCatalogs.Catalog catalog, ResourceLocation id) {
        var entry = catalog.entry(id);
        assertNotNull(entry, id::toString);
        return entry;
    }

    public static ProgramNodeType<?> assertNode(ProgramNodeLookup lookup, ResourceLocation id) {
        var node = lookup.find(id);
        assertNotNull(node, id::toString);
        return node;
    }

    public static ProgramNodeSchema assertSchema(ProgramCatalogs.Catalog catalog, ResourceLocation id, JsonElement configuration) {
        var schema = catalog.schema(id, configuration);
        assertNotNull(schema, () -> id + ": " + configuration);
        return schema;
    }

    public static CompiledProgram assertCompiled(ProgramCompileResult result) {
        assertTrue(result.valid(), () -> result.diagnostics().toString());
        var program = result.program();
        assertNotNull(program);
        return program;
    }

    public static ProgramCatalogs.Definition require(ResourceLocation category) {
        var live = PROGRAM_CATALOGS.require(category);
        return PROGRAM_CATALOGS.define(category, live.categoryNodeTypes(), live.categoryExecutors(),
                from(live.editorCatalog()), live.limits(), live.spatialLimits());
    }

    public static ProgramCatalogs.Definition mentalout() {
        return require(PrecisionProgramNodeCatalog.CONTROL);
    }

    public static ProgramVmResult execute(ResourceLocation category, CompiledProgram program, long gameTime, Object runtime,
                                          ProgramActionTransaction transaction) {
        int maxNodes = ProgramLimits.DEFAULT.maxNodes();
        return PROGRAM_RUNTIME.session(program).run(gameTime, maxNodes * maxNodes + 1, require(category).executors(),
                PROGRAM_RUNTIME.frame(transaction, runtime));
    }

    public static ProgramCatalogs.Catalog from(ProgramCatalogs.Catalog live) {
        var entries = new LinkedHashMap<ResourceLocation, ProgramCatalogs.Entry>();
        for (var entry : live.entries()) {
            var type = PROGRAM_CATALOGS.originalType(entry);
            if (type != entry.type()) entry = original(entry, type);
            entries.put(entry.id(), entry);
        }
        return PROGRAM_CATALOGS.catalog(live.category(), entries);
    }

    private static <C> ProgramCatalogs.Entry original(
            ProgramCatalogs.Entry entry, ProgramNodeType<C> type) {
        var configuration = entry.defaultConfiguration();
        configuration.getAsJsonObject().remove(PROGRAM_CATALOGS.groupMode());
        var decoded = type.configurationCodec().parse(JsonOps.INSTANCE, configuration).getOrThrow();
        return PROGRAM_CATALOGS.entry(entry.id(), type, configuration, type.resolvedSchema(decoded),
                entry.group(), entry.displayName(), entry.translationKey(), entry.portTranslationPrefix(),
                entry.visible(), entry.metadata());
    }
}
