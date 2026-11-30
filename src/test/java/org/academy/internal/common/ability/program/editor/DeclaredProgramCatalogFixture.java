package org.academy.internal.common.ability.program.editor;

import org.academy.internal.common.ability.program.ProgramFactorCatalog;

import java.util.LinkedHashMap;

/** Supplies the skill services' original Java payloads to tests that use fake world targets. */
public final class DeclaredProgramCatalogFixture {
    private DeclaredProgramCatalogFixture() {}

    public static ProgramEditorNodeCatalog from(ProgramEditorNodeCatalog live) {
        var entries = new LinkedHashMap<net.minecraft.resources.Identifier, ProgramEditorNodeCatalog.Entry>();
        for (var entry : live.entries()) {
            if (entry.type() instanceof ProgramFactorCatalog.Adapter<?> adapter && adapter.source().equals(entry.id())) {
                entry = original(entry, adapter);
            }
            entries.put(entry.id(), entry);
        }
        return new ProgramEditorNodeCatalog(live.category(), entries);
    }

    private static <C> ProgramEditorNodeCatalog.Entry original(
            ProgramEditorNodeCatalog.Entry entry, ProgramFactorCatalog.Adapter<C> adapter) {
        var type = adapter.original();
        var configuration = entry.defaultConfiguration();
        var decoded = type.configurationCodec().parse(com.mojang.serialization.JsonOps.INSTANCE, configuration).getOrThrow();
        return new ProgramEditorNodeCatalog.Entry(entry.id(), type, configuration, type.resolvedSchema(decoded),
                entry.group(), entry.displayName(), entry.translationKey(), entry.portTranslationPrefix(),
                entry.visible(), entry.metadata());
    }
}
