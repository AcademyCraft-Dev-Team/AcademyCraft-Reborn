package org.academy.internal.common.ability.program.editor;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.ProgramNodeSchema;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.api.common.ability.program.registry.ProgramNodeLookup;
import org.academy.internal.common.ability.program.ProgramFactorCatalog;
import org.academy.internal.common.ability.program.ProgramGroupAction;

import java.util.LinkedHashMap;

import static org.junit.jupiter.api.Assertions.assertNotNull;

public final class DeclaredProgramCatalogFixture {
    private DeclaredProgramCatalogFixture() {}

    public static ProgramEditorNodeCatalog.Entry assertEntry(ProgramEditorNodeCatalog catalog, ResourceLocation id) {
        var entry = catalog.entry(id);
        assertNotNull(entry, id::toString);
        return entry;
    }

    public static ProgramNodeType<?> assertNode(ProgramNodeLookup lookup, ResourceLocation id) {
        var node = lookup.find(id);
        assertNotNull(node, id::toString);
        return node;
    }

    public static ProgramNodeSchema assertSchema(ProgramEditorNodeCatalog catalog, ResourceLocation id, JsonElement configuration) {
        var schema = catalog.schema(id, configuration);
        assertNotNull(schema, () -> id + ": " + configuration);
        return schema;
    }

    public static ProgramEditorNodeCatalog from(ProgramEditorNodeCatalog live) {
        var entries = new LinkedHashMap<ResourceLocation, ProgramEditorNodeCatalog.Entry>();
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
