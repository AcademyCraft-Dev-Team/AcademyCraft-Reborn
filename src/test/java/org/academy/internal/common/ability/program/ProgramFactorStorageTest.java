package org.academy.internal.common.ability.program;

import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.structure.StructureRef;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class ProgramFactorStorageTest {
    private static final ProgramFactor.Text TEXT = new ProgramFactor.Text("a [test] \n 中");
    private static final ProgramFactor.Numeric NUMBER = new ProgramFactor.Numeric(-1.25);
    private static final ProgramFactor.Entity ENTITY = new ProgramFactor.Entity(new UUID(1, 2));

    @Test
    void allKindsRoundTripThroughTheSharedVariableEnvelope() {
        var structure = new StructureRef(new UUID(3, 4), Identifier.parse("minecraft:overworld"),
                Identifier.parse("academy:native"), Long.MAX_VALUE);
        var values = List.of(TEXT, NUMBER, ENTITY, ProgramFactor.Empty.INSTANCE,
                new ProgramFactor.Logical(true), new ProgramFactor.Vector(new ProgramVector(0, -3.4, 5.7)),
                new ProgramFactor.Structure(new ProgramStructureReference(structure, new UUID(5, 6))),
                new ProgramFactor.Collection(List.of()), new ProgramFactor.PackageReference("program a"));
        for (var factor : values) {
            var value = new ProgramValue<>(ProgramValueTypes.FACTOR, factor);
            assertEquals(value, ProgramSharedVariables.decode(ProgramSharedVariables.encode(value)));
        }
        var mixed = new ProgramFactor.Collection(values);
        assertEquals(mixed, ProgramFactorStorage.decode(ProgramFactorStorage.encode(mixed)));
        var empty = new ProgramFactor.Collection(List.of());
        var decoded = ProgramFactorStorage.decode(ProgramFactorStorage.encode(empty));
        assertNotEquals(ProgramFactor.Empty.INSTANCE, decoded);
        assertEquals(empty, decoded);
    }

    @Test
    void collectionsAreStableUniqueAndUseOneBasedFlooredIndices() {
        var left = new ProgramFactor.Collection(List.of(NUMBER, TEXT, NUMBER, ENTITY));
        var right = new ProgramFactor.Collection(List.of(ENTITY, TEXT, ProgramFactor.Empty.INSTANCE));
        assertEquals(List.of(NUMBER, TEXT, ENTITY), left.values());
        assertEquals(List.of(NUMBER, TEXT, ENTITY, ProgramFactor.Empty.INSTANCE), left.union(right).values());
        assertEquals(List.of(TEXT, ENTITY), left.intersection(right).values());
        assertEquals(List.of(NUMBER), left.difference(right).values());
        assertEquals(TEXT, left.at(new ProgramFactor.Numeric(2.75)));
        assertEquals(ProgramFactor.Empty.INSTANCE, left.at(new ProgramFactor.Numeric(0.9)));
        assertEquals(ProgramFactor.Empty.INSTANCE, left.at(new ProgramFactor.Numeric(4)));
        assertEquals(-2, NUMBER.floorToInt(-2, 2));
        assertThrows(IllegalArgumentException.class, () -> NUMBER.floorToInt(-1, 2));
    }

    @Test
    void generalSelectionsCanBeIndexedAndCombinedButCannotExceed1024Targets() {
        var positions = IntStream.range(0, 1024)
                .<ProgramFactor>mapToObj(i -> new ProgramFactor.Vector(new ProgramVector(i % 32, 0, Math.floorDiv(i, 32))))
                .toList();
        var selection = new ProgramFactor.Collection(positions);
        assertEquals(positions.getLast(), selection.at(new ProgramFactor.Numeric(1024)));
        assertEquals(ProgramFactor.Empty.INSTANCE, selection.at(new ProgramFactor.Numeric(1025)));
        assertEquals(selection, selection.union(new ProgramFactor.Collection(List.of(positions.getFirst()))));
        assertThrows(IllegalArgumentException.class, () -> selection.union(new ProgramFactor.Collection(List.of(ENTITY))));
        assertThrows(IllegalArgumentException.class, () -> selection.union(new ProgramFactor.Collection(
                List.of(new ProgramFactor.Vector(new ProgramVector(55, 0, 0))))));
    }

    @Test
    void largeBlockSelectionsSupportFilteringAndIndexingWithoutExpandingOtherBudgets() {
        int max = ProgramFactor.Collection.MAX_BLOCK_POSITIONS;
        var centers = IntStream.range(0, max + 1).<ProgramFactor>mapToObj(i ->
                new ProgramFactor.Vector(new ProgramVector(i % 128 - 63.5, -2.5, Math.floorDiv(i, 128) + .5))).toList();
        var full = new ProgramFactor.Collection(centers.subList(0, max));
        assertEquals(centers.get(max - 1), full.at(new ProgramFactor.Numeric(max)));
        assertEquals(ProgramFactor.Empty.INSTANCE, full.at(new ProgramFactor.Numeric(max + 1)));
        var filtered = full.difference(new ProgramFactor.Collection(List.of(centers.getFirst())));
        assertEquals(centers.subList(1, max), filtered.values());
        assertEquals(filtered, full.intersection(filtered));
        assertThrows(IllegalArgumentException.class, () -> new ProgramFactor.Collection(centers));
        assertThrows(IllegalArgumentException.class, () -> filtered.union(new ProgramFactor.Collection(List.of(ENTITY))));
        assertThrows(IllegalArgumentException.class, () -> new ProgramFactor.Collection(List.of(full)));
        assertThrows(IllegalArgumentException.class, () -> ProgramFactorStorage.encode(full));
    }

    @Test
    void expandedBlockBudgetAppliesOnlyAtTheTopLevel() {
        int limit = ProgramFactor.Collection.MAX_MEMBERS;
        var centers = IntStream.rangeClosed(0, limit).<ProgramFactor>mapToObj(i ->
                new ProgramFactor.Vector(new ProgramVector(i + .5, .5, .5))).toList();
        var small = new ProgramFactor.Collection(centers.subList(0, limit));
        var large = new ProgramFactor.Collection(centers);
        assertEquals(List.of(small), new ProgramFactor.Collection(List.of(small)).values());
        assertThrows(IllegalArgumentException.class, () -> new ProgramFactor.Collection(List.of(large)));
        assertThrows(IllegalArgumentException.class, () -> new ProgramFactor.Collection(
                Collections.nCopies(ProgramFactor.Collection.MAX_BLOCK_POSITIONS, large)));
    }

    @Test
    void malformedAndExcessiveValuesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ProgramFactor.Numeric(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> ProgramFactorStorage.decode("2:[\"empty\"]"));
        assertThrows(IllegalArgumentException.class, () -> ProgramFactorStorage.decode("1:[\"number\",1e999]"));
        assertThrows(IllegalArgumentException.class, () -> ProgramFactorStorage.decode("1:[\"number\",\"1\"]"));
        assertThrows(IllegalArgumentException.class, () -> ProgramFactorStorage.decode("1:[\"empty\",123]"));
        assertThrows(IllegalArgumentException.class,
                () -> ProgramFactorStorage.encode(new ProgramFactor.Text("a".repeat(ProgramFactorStorage.MAX_LENGTH))));
    }
}
