package org.academy.internal.common.ability.program;

import com.google.gson.JsonElement;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramNodeSchema;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.internal.common.ability.program.compile.CompiledProgram;
import org.academy.internal.common.ability.program.compile.ProgramCompileResult;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.registry.ProgramNodeLookup;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class ProgramAssertions {
    private ProgramAssertions() {
    }

    public static CompiledProgram assertCompiled(ProgramCompileResult result) {
        assertTrue(result.valid(), () -> result.diagnostics().toString());
        var program = result.program();
        assertNotNull(program);
        return program;
    }

    public static ProgramEditorNodeCatalog.Entry assertEntry(ProgramEditorNodeCatalog catalog, Identifier id) {
        var entry = catalog.entry(id);
        assertNotNull(entry, id::toString);
        return entry;
    }

    public static ProgramNodeType<?> assertNode(ProgramNodeLookup lookup, Identifier id) {
        var node = lookup.find(id);
        assertNotNull(node, id::toString);
        return node;
    }

    public static ProgramNodeSchema assertSchema(ProgramEditorNodeCatalog catalog, Identifier id, JsonElement configuration) {
        var schema = catalog.schema(id, configuration);
        assertNotNull(schema, () -> id + ": " + configuration);
        return schema;
    }
}
