package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramBook;
import org.academy.api.common.ability.program.ProgramEditorLayout;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProgramBookTest {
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
