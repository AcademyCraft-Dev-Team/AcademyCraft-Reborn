package org.academy.internal.client.ability.program;

import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramValueType;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.junit.jupiter.api.Test;

import static org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture.assertEntry;
import static org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture.assertSchema;
import static org.junit.jupiter.api.Assertions.*;

class ProgramConnectionDefaultsTest {
    @Test
    void scalarConstantsMatchDraggedInputsWithoutChangingPaletteDefaults() {
        var catalog = AbilityProgramDefinitions.require(AcademyCraft.academy("accelerator")).editorCatalog();
        var entry = assertEntry(catalog, CommonProgramNodeIds.SCALAR_CONSTANT);
        for (var type : new ProgramValueType[]{
                ProgramValueTypes.FLOAT, ProgramValueTypes.INTEGER,
                ProgramValueTypes.BIG_INTEGER, ProgramValueTypes.BOOLEAN}) {
            var configuration = ProgramConfigurationOptions.defaultsForConnection(catalog, entry, type, true);
            assertNotNull(configuration, type.toString());
            assertEquals(type, assertSchema(catalog, entry.id(), configuration).outputs().getFirst().type());
        }
        assertEquals("integer", entry.defaultConfiguration().getAsJsonObject().get("type").getAsString());
        assertNull(ProgramConfigurationOptions.defaultsForConnection(
                catalog, entry, ProgramValueTypes.ENTITY_REFERENCE, true));
    }

    @Test
    void downstreamComparisonMatchesFloatingPointOutput() {
        var catalog = AbilityProgramDefinitions.require(AcademyCraft.academy("accelerator")).editorCatalog();
        var entry = assertEntry(catalog, CommonProgramNodeIds.NUMERIC_COMPARE);
        var configuration = ProgramConfigurationOptions.defaultsForConnection(
                catalog, entry, ProgramValueTypes.FLOAT, false);
        assertNotNull(configuration);
        var schema = assertSchema(catalog, entry.id(), configuration);
        assertEquals(ProgramValueTypes.FLOAT, schema.input("left").orElseThrow().type());
        assertEquals(ProgramValueTypes.FLOAT, schema.input("right").orElseThrow().type());
    }
}
