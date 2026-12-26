package org.academy.internal.client.ability.program;

import org.academy.api.common.ability.program.ProgramValueType;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProgramConnectionDefaultsTest {
    @Test
    void scalarConstantsMatchDraggedInputsWithoutChangingPaletteDefaults() {
        var catalog = AbilityProgramDefinitions.mentalout().editorCatalog();
        var entry = catalog.entry(CommonProgramNodeIds.SCALAR_CONSTANT);
        assertNotNull(entry);
        for (var type : new ProgramValueType[]{
                ProgramValueTypes.FLOAT, ProgramValueTypes.INTEGER,
                ProgramValueTypes.BIG_INTEGER, ProgramValueTypes.BOOLEAN}) {
            var configuration = ProgramConfigurationOptions.defaultsForConnection(catalog, entry, type, true);
            assertNotNull(configuration, type.toString());
            var schema = catalog.schema(entry.id(), configuration);
            assertNotNull(schema);
            assertEquals(type, schema.outputs().getFirst().type());
        }
        assertEquals("integer", entry.defaultConfiguration().getAsJsonObject().get("type").getAsString());
        assertNull(ProgramConfigurationOptions.defaultsForConnection(
                catalog, entry, ProgramValueTypes.ENTITY_REFERENCE, true));
    }

    @Test
    void downstreamComparisonMatchesFloatingPointOutput() {
        var catalog = AbilityProgramDefinitions.mentalout().editorCatalog();
        var entry = catalog.entry(CommonProgramNodeIds.NUMERIC_COMPARE);
        assertNotNull(entry);
        var configuration = ProgramConfigurationOptions.defaultsForConnection(
                catalog, entry, ProgramValueTypes.FLOAT, false);
        assertNotNull(configuration);
        var schema = catalog.schema(entry.id(), configuration);
        assertNotNull(schema);
        assertEquals(ProgramValueTypes.FLOAT, schema.input("left").orElseThrow().type());
        assertEquals(ProgramValueTypes.FLOAT, schema.input("right").orElseThrow().type());
    }
}
