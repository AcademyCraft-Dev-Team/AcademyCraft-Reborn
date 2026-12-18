package org.academy.addon;

import org.academy.internal.common.ability.program.*;

import org.academy.internal.common.ability.program.precision.PrecisionGraph;
import org.academy.addon.common.mentalout.skills.lv5.PrecisionOperation;
import org.academy.addon.common.mentalout.precision.PrecisionProgramBookMigrator;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeIds;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AddonProgramBookTest {
    @org.junit.jupiter.api.BeforeAll
    static void registerPrograms() {
        AddonPrograms.setup();
    }

    @Test
    void migratesPrecisionSlotsAndPreservesRevisionAndLayout() {
        var data = new PrecisionOperation.Data();
        data.replaceSlot(1, precisionGraph());
        var owner = UUID.fromString("6c11a1e7-fca1-42af-9c97-c74a7bd3b2a0");

        var migrated = PrecisionProgramBookMigrator.migrate(owner, data);

        assertTrue(migrated.complete());
        assertEquals(10, migrated.book().slots().size());
        assertEquals(data.revision(), migrated.book().revision());
        assertTrue(migrated.book().slot(0).empty());
        var program = migrated.book().slot(1).program();
        assertEquals(PrecisionProgramNodeCatalog.CONTROL, program.category());
        assertTrue(program.graph().nodes().stream().anyMatch(node ->
                node.type().equals(PrecisionProgramNodeIds.ON_CAST)));
        assertEquals(16.0, program.editorLayout().nodePositions().get(7).x());
    }

    @Test
    void migratedProgramIdsAreStablePerOwnerAndSlot() {
        var data = new PrecisionOperation.Data();
        data.replaceSlot(0, precisionGraph());
        var firstOwner = UUID.fromString("71c69c7a-6524-4f2f-9a41-d716280f4d3a");
        var otherOwner = UUID.fromString("cb291e61-847d-458b-9765-30c05ccb0a44");

        var first = PrecisionProgramBookMigrator.migrate(firstOwner, data)
                .book().slot(0).program().id();
        var repeated = PrecisionProgramBookMigrator.migrate(firstOwner, data)
                .book().slot(0).program().id();
        var other = PrecisionProgramBookMigrator.migrate(otherOwner, data)
                .book().slot(0).program().id();

        assertEquals(first, repeated);
        assertNotEquals(first, other);
    }

    @Test
    void copyingLegacyDataDefersMigrationUntilTheRealOwnerIsKnown() {
        var data = new PrecisionOperation.Data();
        data.replaceSlot(0, precisionGraph());
        var copy = data.copy();
        var firstOwner = UUID.fromString("a7227268-f8c0-4e33-8830-bae262352796");
        var otherOwner = UUID.fromString("8e797611-d098-4862-8e26-e3933cb2ca00");

        var first = PrecisionProgramBookMigrator.migrate(firstOwner, data)
                .book().slot(0).program().id();
        var other = PrecisionProgramBookMigrator.migrate(otherOwner, copy)
                .book().slot(0).program().id();

        assertNotEquals(first, other);
    }

    private static PrecisionGraph precisionGraph() {
        return new PrecisionGraph(
                List.of(
                        new PrecisionGraph.Node(7, PrecisionGraph.NodeKind.ROSTER, 0.0, 16.0, 20.0),
                        new PrecisionGraph.Node(3, PrecisionGraph.NodeKind.MENTAL_STUPOR, 20.0, 96.0, 20.0)
                ),
                List.of(new PrecisionGraph.Edge(7, 0, 3, 0))
        );
    }
}
