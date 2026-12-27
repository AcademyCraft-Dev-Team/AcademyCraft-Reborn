package org.academy.addon.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.academy.api.common.ability.program.ProgramCatalogs;
import org.academy.api.common.ability.program.ProgramLimits;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.api.common.ability.program.ProgramVmResult;
import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeCatalog;

import java.util.LinkedHashMap;

import static org.academy.AcademyServices.PROGRAM_CATALOGS;
import static org.academy.AcademyServices.PROGRAM_RUNTIME;

public final class AddonProgramFixture {
    private AddonProgramFixture() {}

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
        var entries = new LinkedHashMap<net.minecraft.resources.ResourceLocation, ProgramCatalogs.Entry>();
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
        var decoded = type.configurationCodec().parse(com.mojang.serialization.JsonOps.INSTANCE, configuration).getOrThrow();
        return PROGRAM_CATALOGS.entry(entry.id(), type, configuration, type.resolvedSchema(decoded),
                entry.group(), entry.displayName(), entry.translationKey(), entry.portTranslationPrefix(),
                entry.visible(), entry.metadata());
    }
}
