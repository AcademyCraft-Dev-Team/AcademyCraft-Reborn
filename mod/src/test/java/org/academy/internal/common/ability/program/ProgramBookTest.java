package org.academy.internal.common.ability.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramBook;
import org.academy.api.common.ability.program.ProgramEditorLayout;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramPackage;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProgramBookTest {
    @Test
    void compatibleProgramsAllowEmptySlotsButCheckFilledSlotSchemaAndCategory() {
        var category = PrecisionProgramNodeCatalog.CONTROL;
        var other = ResourceLocation.parse("academy:other");
        var current = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                "Current", category, ProgramGraph.EMPTY, ProgramEditorLayout.EMPTY);
        var future = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION + 1, UUID.randomUUID(),
                "Future", category, ProgramGraph.EMPTY, ProgramEditorLayout.EMPTY);
        var empty = ProgramBook.empty(4);
        var filled = empty.replaceSlot(3, current);

        assertTrue(empty.hasCompatiblePrograms(category));
        assertTrue(filled.hasCompatiblePrograms(category));
        assertFalse(filled.hasCompatiblePrograms(other));
        assertFalse(filled.replaceSlot(1, future).hasCompatiblePrograms(category));
    }

    @Test
    void packageCompatibilityChecksCategoryWithoutApplyingSlotSchemaRules() {
        var category = PrecisionProgramNodeCatalog.CONTROL;
        var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION + 1, UUID.randomUUID(),
                "Library", category, ProgramGraph.EMPTY, ProgramEditorLayout.EMPTY);
        var library = new ProgramPackage("library", program, List.of(), List.of());
        var book = ProgramBook.empty(1).withPackages(Map.of(library.name(), library));

        assertTrue(book.hasCompatiblePrograms(category));
        assertFalse(book.hasCompatiblePrograms(ResourceLocation.parse("academy:other")));
    }

    @Test
    void replacementIsImmutableAndIncrementsSemanticRevision() {
        var empty = ProgramBook.empty(4);
        var program = new AbilityProgram(
                AbilityProgram.CURRENT_SCHEMA_VERSION,
                UUID.randomUUID(),
                "Test",
                PrecisionProgramNodeCatalog.CONTROL,
                ProgramGraph.EMPTY,
                ProgramEditorLayout.EMPTY
        );

        var changed = empty.replaceSlot(2, program);

        assertNull(empty.slot(2).program());
        assertEquals(program, changed.slot(2).program());
        assertEquals(0, empty.revision());
        assertEquals(1, changed.revision());
        assertEquals(1, changed.select(2).revision());
        assertEquals(2, changed.select(2).selectedSlot());
    }

    @Test
    void resizingPreservesProgramsRevisionAndSelectedSlot() {
        var program = new AbilityProgram(
                AbilityProgram.CURRENT_SCHEMA_VERSION,
                UUID.randomUUID(),
                "Resize",
                PrecisionProgramNodeCatalog.CONTROL,
                ProgramGraph.EMPTY,
                ProgramEditorLayout.EMPTY
        );
        var original = ProgramBook.empty(4).replaceSlot(3, program).select(3);

        var resized = original.resize(10);

        assertEquals(10, resized.slots().size());
        assertEquals(original.revision(), resized.revision());
        assertEquals(3, resized.selectedSlot());
        assertEquals(program, resized.slot(3).program());
        assertTrue(resized.slot(9).empty());
    }
}
