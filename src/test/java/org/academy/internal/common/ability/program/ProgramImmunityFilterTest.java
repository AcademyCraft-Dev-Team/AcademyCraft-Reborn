package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeIds;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeIds;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ProgramImmunityFilterTest {
    @Test
    void partitionsDistinctEntitiesInInputOrderAndReportsPresence() {
        var checked = new ArrayList<>();
        var result = ProgramImmunityFilter.execute(inputs(List.of("normal", "immune", "other", "immune")), entity -> {
            checked.add(entity);
            return entity.equals("immune");
        });
        assertEquals(List.of("normal", "other"), result.outputs().get("entities").value());
        assertEquals(List.of("immune"), result.outputs().get("immune_entities").value());
        assertEquals(true, result.outputs().get("result").value());
        assertEquals(List.of("normal", "immune", "other"), checked);
    }

    @Test
    void excludedTargetsDoNotEnterEitherPartitionOrTriggerImmunity() {
        var result = ProgramImmunityFilter.execute(inputs(List.of("rider", "free", "mount", "rider")),
                "free"::equals, target -> {
                    assertEquals("free", target);
                    return false;
                });
        assertEquals(List.of("free"), result.outputs().get("entities").value());
        assertEquals(List.of(), result.outputs().get("immune_entities").value());
        assertEquals(false, result.outputs().get("result").value());
    }

    @Test
    void emptyAndFullyProtectedCollectionsProduceUsableEmptyOutputs() {
        var empty = ProgramImmunityFilter.execute(inputs(List.of()), _ -> fail("Empty input must not query protection"));
        assertEquals(List.of(), empty.outputs().get("entities").value());
        assertEquals(List.of(), empty.outputs().get("immune_entities").value());
        assertEquals(false, empty.outputs().get("result").value());
        var all = ProgramImmunityFilter.execute(inputs(List.of("a", "b")), _ -> true);
        assertEquals(List.of(), all.outputs().get("entities").value());
        assertEquals(List.of("a", "b"), all.outputs().get("immune_entities").value());
        assertEquals(true, all.outputs().get("result").value());
        var none = ProgramImmunityFilter.execute(inputs(List.of("a", "b")), _ -> false);
        assertEquals(List.of("a", "b"), none.outputs().get("entities").value());
        assertEquals(false, none.outputs().get("result").value());
    }

    @Test
    void filtersAreVisibleExclusiveCategoryQueriesWithTypedPortsAndExecutors() {
        var categories = Map.of(
                TeleportProgramNodeCatalog.TELEPORT, TeleportProgramNodeIds.FILTER_SPATIAL_IMMUNITY,
                PrecisionProgramNodeCatalog.MENTALOUT, PrecisionProgramNodeIds.FILTER_MENTAL_IMMUNITY);
        categories.forEach((category, id) -> {
            var definition = AbilityProgramDefinitions.require(category);
            var entry = definition.editorCatalog().entry(id);
            assertNotNull(entry);
            assertTrue(entry.visible());
            assertEquals(ProgramEditorNodeCatalog.Group.FILTER, entry.group());
            assertEquals(Set.of(category), entry.type().scope().allowedCategories());
            assertEquals(ProgramNodePurity.WORLD_QUERY, entry.type().purity());
            assertNotNull(definition.executors().find(id));
            var schema = definition.editorCatalog().schema(id, new JsonObject());
            assertNotNull(schema);
            assertEquals(ProgramValueTypes.ENTITY_SET, schema.input("entities").orElseThrow().type());
            assertEquals(ProgramValueTypes.ENTITY_SET, schema.output("entities").orElseThrow().type());
            assertEquals(ProgramValueTypes.ENTITY_SET, schema.output("immune_entities").orElseThrow().type());
            assertEquals(ProgramValueTypes.BOOLEAN, schema.output("result").orElseThrow().type());
            for (var other : AbilityProgramDefinitions.all()) {
                if (!other.category().equals(category)) assertNull(other.nodeLookup().find(id));
            }
        });
    }

    private static ProgramInputView inputs(List<?> entities) {
        return new ProgramInputView(Map.of("entities", List.of(new ProgramValue<>(ProgramValueTypes.ENTITY_SET, entities))));
    }
}
