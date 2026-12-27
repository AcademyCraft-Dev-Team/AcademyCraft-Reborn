package org.academy.internal.gui.map;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.structure.StructureRef;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.academy.internal.gui.map.ChunkMapSelection.SourceGesture.*;
import static org.junit.jupiter.api.Assertions.*;

class ChunkMapSelectionTest {
    private static final ResourceKey<Level> OVERWORLD =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:overworld"));
    private static final ResourceKey<Level> NETHER =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:the_nether"));
    private static final ChunkPos START = new ChunkPos(-1, 0);
    private static final ChunkPos END = new ChunkPos(1, 0);

    @Test
    void controlClickTogglesWhileControlDragUnionsAndSubtractRequiresADrag() {
        var selection = new ChunkMapSelection();
        assertTrue(selection.apply(REPLACE.candidate(selection.source(), OVERWORLD, START, END, false, 9)));
        assertEquals(Set.of(START), selection.source().chunks());
        assertTrue(selection.apply(CONTROL.candidate(selection.source(), OVERWORLD, END, END, false, 9)));
        assertEquals(Set.of(START, END), selection.source().chunks());
        assertTrue(selection.apply(CONTROL.candidate(selection.source(), OVERWORLD, END, START, true, 9)));
        assertEquals(3, selection.source().chunks().size());
        assertTrue(selection.apply(CONTROL.candidate(selection.source(), OVERWORLD, START, START, false, 9)));
        assertFalse(selection.apply(SUBTRACT.candidate(selection.source(), OVERWORLD, END, END, false, 9)));
        assertTrue(selection.apply(SUBTRACT.candidate(selection.source(), OVERWORLD, START, END, true, 9)));
        assertNull(ChunkMapSelection.wireShape(selection.source()));
    }

    @Test
    void rejectedOrStaleEditsLeaveTheCommittedShapeIntact() {
        var selection = new ChunkMapSelection();
        var stale = REPLACE.candidate(selection.source(), OVERWORLD, START, END, true, 9);
        assertTrue(selection.apply(REPLACE.candidate(selection.source(), OVERWORLD, START, START, false, 9)));
        var saved = selection.source();
        assertFalse(selection.apply(stale));
        var overLimit = CONTROL.candidate(saved, OVERWORLD, START, new ChunkPos(8, 0), true, 99);
        assertEquals(ChunkMapSelection.Rejection.COUNT, overLimit.rejection());
        assertFalse(selection.apply(overLimit));
        assertEquals(ChunkMapSelection.Rejection.SPAN,
                CONTROL.candidate(saved, OVERWORLD, new ChunkPos(63, 0), END, false, 9).rejection());
        assertEquals(ChunkMapSelection.Rejection.WRONG_DIMENSION,
                REPLACE.candidate(saved, NETHER, START, END, true, 9).rejection());
        assertSame(saved, selection.source());
    }

    @Test
    void onlyOrdinaryEntitiesCanTargetAnotherDimension() {
        var selection = new ChunkMapSelection();
        var destination = new ChunkMapSelection.EntityTarget(NETHER, 4, 10);
        var uuid = UUID.randomUUID();
        selection.selectEntity(new ChunkMapSelection.EntitySource(OVERWORLD, uuid, null, 1, 2, 0, 0));
        assertTrue(selection.setEntityTarget(destination));
        var ref = new StructureRef(UUID.randomUUID(), OVERWORLD.location(), ResourceLocation.parse("academy:sublevel"), 12);
        var structure = new ProgramStructureReference(ref, UUID.randomUUID());
        selection.selectEntity(new ChunkMapSelection.EntitySource(OVERWORLD, null, structure, 3, -1, 0, 0));
        assertNull(selection.entity().target());
        assertFalse(selection.setEntityTarget(destination));
        assertTrue(selection.setEntityTarget(new ChunkMapSelection.EntityTarget(OVERWORLD, 4, 10)));
    }
}
