package org.academy.internal.common.ability.program.editor;

import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;
import org.academy.internal.common.ability.program.ProgramFactorCatalog;
import org.academy.internal.common.ability.program.ProgramGroupAction;
import org.academy.api.common.ability.program.ProgramNodeType;

import java.util.LinkedHashMap;

/** Supplies the skill services' original Java payloads to tests that use fake world targets. */
public final class DeclaredProgramCatalogFixture {
    private DeclaredProgramCatalogFixture() {}

    public static ProgramEditorNodeCatalog from(ProgramEditorNodeCatalog live) {
        var entries = new LinkedHashMap<Identifier, ProgramEditorNodeCatalog.Entry>();
        for (var entry : live.entries()) {
            var group = entry.type() instanceof ProgramGroupAction<?> grouped ? grouped : null;
            var type = group == null ? entry.type() : group.original();
            if (type instanceof ProgramFactorCatalog.Adapter<?> adapter && adapter.source().equals(entry.id())) {
                type = adapter.original();
            }
            if (type != entry.type()) entry = original(entry, type);
            entries.put(entry.id(), entry);
        }
        return new ProgramEditorNodeCatalog(live.category(), entries);
    }

    private static <C> ProgramEditorNodeCatalog.Entry original(
            ProgramEditorNodeCatalog.Entry entry, ProgramNodeType<C> type) {
        var configuration = entry.defaultConfiguration();
        configuration.getAsJsonObject().remove(ProgramGroupAction.MODE);
        var decoded = type.configurationCodec().parse(JsonOps.INSTANCE, configuration).getOrThrow();
        return new ProgramEditorNodeCatalog.Entry(entry.id(), type, configuration, type.resolvedSchema(decoded),
                entry.group(), entry.displayName(), entry.translationKey(), entry.portTranslationPrefix(),
                entry.visible(), entry.metadata());
    }
}
