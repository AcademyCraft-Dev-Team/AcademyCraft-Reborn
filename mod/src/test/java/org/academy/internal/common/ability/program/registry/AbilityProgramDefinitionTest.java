package org.academy.internal.common.ability.program.registry;

import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramNodeRole;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class AbilityProgramDefinitionTest {
    @Test
    void everyBuiltInAbilityCategoryHasAnIsolatedCompilableDefinition() {
        var expected = Set.of(
                AcademyCraft.academy("electromaster"),
                AcademyCraft.academy("teleport"),
                AcademyCraft.academy("accelerator"),
                AcademyCraft.academy("meltdowner"),
                AcademyCraft.academy("aeromanip")
        );
        assertEquals(expected, AbilityProgramDefinitions.all().stream()
                .map(AbilityProgramDefinition::category)
                .collect(Collectors.toSet()));

        var entryIds = new HashSet<Identifier>();
        for (var category : expected) {
            var definition = AbilityProgramDefinitions.require(category);
            var entries = definition.categoryNodeTypes().entrySet().stream()
                    .filter(entry -> entry.getValue().role() == ProgramNodeRole.ENTRY)
                    .toList();
            assertEquals(1, entries.size(), category.toString());
            var entry = entries.getFirst();
            assertTrue(entryIds.add(entry.getKey()), entry.getKey().toString());
            assertEquals(Set.of(category), entry.getValue().scope().allowedCategories());
            assertTrue(definition.compile(new ProgramGraph(
                    List.of(new ProgramGraph.Node(
                            0,
                            entry.getKey(),
                            entry.getValue().schemaVersion(),
                            new JsonObject()
                    )),
                    List.of()
            ), Set.of()).valid(), category.toString());
        }
    }

    @Test
    void definitionIndexRejectsDuplicateAbilityCategories() {
        var definition = AbilityProgramDefinitions.require(AcademyCraft.academy("accelerator"));

        assertThrows(IllegalStateException.class, () ->
                AbilityProgramDefinitions.index(List.of(definition, definition)));
    }
}
