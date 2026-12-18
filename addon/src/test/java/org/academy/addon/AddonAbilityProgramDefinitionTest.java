package org.academy.addon;

import org.academy.internal.common.ability.program.ProgramFactorCatalog;

import org.academy.internal.common.ability.program.registry.*;

import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.precision.PrecisionGraph;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.migration.PrecisionProgramAliases;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class AddonAbilityProgramDefinitionTest {
    @Test
    void addonProgramsHaveClientAndServerRoutes() {
        for (var category : List.of(AcademyCraft.academy("darkmatter"), AcademyCraft.academy("mentalout"))) {
            assertTrue(org.academy.internal.common.ability.program.AbilityProgramManager.isSupportedCategory(category));
            assertTrue(org.academy.internal.client.ability.program.AbilityProgramEditorClient.isSupportedCategoryId(category));
        }
    }

    @Test
    void precisionOptionsRetainAllChoices() {
        assertEquals(7, precisionOptions(PrecisionGraph.NodeKind.ABILITY_SUPPORTED));
        assertEquals(2, precisionOptions(PrecisionGraph.NodeKind.SORT_BY_DISTANCE));
        assertEquals(8, precisionOptions(PrecisionGraph.NodeKind.TYPE_FILTER));
    }

    private static int precisionOptions(PrecisionGraph.NodeKind kind) {
        var catalog = AbilityProgramDefinitions.precision().editorCatalog();
        return org.academy.internal.client.ability.program.ProgramConfigurationOptions.options(
                catalog.entry(PrecisionProgramNodeIds.id(kind)),
                "parameter", new com.google.gson.JsonPrimitive(kind.defaultParameter())).size();
    }

    @org.junit.jupiter.api.BeforeAll
    static void registerPrograms() {
        AddonPrograms.setup();
    }

    @Test
    void mentaloutDefinitionComposesCategoryAndCommonRuntimeLayers() {
        var definition = AbilityProgramDefinitions.precision();

        assertEquals(PrecisionProgramNodeCatalog.CONTROL, definition.category());
        assertEquals(ProgramLimits.DEFAULT, definition.limits());
        assertSame(
                PrecisionProgramNodeCatalog.INSTANCE.find(PrecisionProgramNodeIds.ON_CAST),
                definition.nodeLookup().find(PrecisionProgramNodeIds.ON_CAST)
        );
        assertSame(
                CommonProgramNodeCatalog.INSTANCE.find(CommonProgramNodeIds.BOOLEAN_CONSTANT),
                definition.nodeLookup().find(CommonProgramNodeIds.BOOLEAN_CONSTANT)
        );
        assertNotNull(definition.executors().find(CommonProgramNodeIds.BOOLEAN_CONSTANT));
        assertNotNull(definition.executors().find(
                PrecisionProgramNodeIds.id(PrecisionGraph.NodeKind.CASTER)));
        var expected = new java.util.HashSet<>(CommonProgramNodeCatalog.INSTANCE.types().keySet());
        expected.addAll(AbilityProgramDefinitions.precision().categoryNodeTypes().keySet());
        java.util.List.copyOf(expected).stream().map(ProgramFactorCatalog::variant)
                .filter(java.util.Objects::nonNull).forEach(expected::add);
        assertEquals(expected, definition.editorCatalog().entries().stream()
                .map(entry -> entry.id()).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void definitionRejectsProgramFromAnotherAbilityCategoryBeforeCompilingGraph() {
        var program = new AbilityProgram(
                AbilityProgram.CURRENT_SCHEMA_VERSION,
                UUID.fromString("76559468-8612-4471-92ed-9e6ed9f2baf7"),
                "Foreign category",
                AcademyCraft.academy("accelerator"),
                ProgramGraph.EMPTY,
                ProgramEditorLayout.EMPTY
        );

        var result = AbilityProgramDefinitions.precision().compile(program, Set.of());

        assertFalse(result.valid());
        assertEquals(ProgramDiagnosticCode.CATEGORY_MISMATCH,
                result.diagnostics().getFirst().code());
    }

    @Test
    void definitionAppliesItsOwnStructuralLimits() {
        var definition = AbilityProgramDefinitions.precision();
        var nodes = new ArrayList<ProgramGraph.Node>();
        for (var id = 0; id <= definition.limits().maxNodes(); id++) {
            var configuration = new JsonObject();
            configuration.addProperty("value", false);
            nodes.add(new ProgramGraph.Node(
                    id,
                    CommonProgramNodeIds.BOOLEAN_CONSTANT,
                    1,
                    configuration
            ));
        }

        var result = AbilityProgramDefinitions.precision().compile(
                new ProgramGraph(nodes, List.of()), Set.of());

        assertFalse(result.valid());
        assertEquals(ProgramDiagnosticCode.TOO_MANY_NODES,
                result.diagnostics().getFirst().code());
    }

    @Test
    void mentaloutEntryNodeCannotLeakIntoAnotherAbilityCategory() {
        var entry = PrecisionProgramNodeCatalog.INSTANCE.find(PrecisionProgramNodeIds.ON_CAST);

        assertNotNull(entry);
        assertTrue(entry.scope().allowsCategory(PrecisionProgramNodeCatalog.CONTROL));
        assertFalse(entry.scope().allowsCategory(AcademyCraft.academy("accelerator")));
    }

    @Test
    void everyBuiltInAbilityCategoryHasAnIsolatedCompilableDefinition() {
        var expected = Set.of(
                AcademyCraft.academy("electromaster"),
                AcademyCraft.academy("teleport"),
                AcademyCraft.academy("accelerator"),
                AcademyCraft.academy("meltdowner"),
                AcademyCraft.academy("aeromanip"),
                AcademyCraft.academy("darkmatter"),
                AcademyCraft.academy("mentalout")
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
    void mentaloutEditorMergesSpatialNodesIntoTargetsAndHidesCanonicalAliases() {
        var catalog = AbilityProgramDefinitions.precision().editorCatalog();
        for (var kind : List.of(
                PrecisionGraph.NodeKind.SIGHT_POSITION,
                PrecisionGraph.NodeKind.ENTITY_POSITION,
                PrecisionGraph.NodeKind.DIRECTION_BETWEEN,
                PrecisionGraph.NodeKind.POSITION_OFFSET
        )) {
            assertEquals(ProgramEditorNodeCatalog.Group.TARGET,
                    catalog.entry(PrecisionProgramNodeIds.id(kind)).group(), kind.name());
        }
        for (var kind : List.of(
                PrecisionGraph.NodeKind.ENTITY_TO_SET,
                PrecisionGraph.NodeKind.UNION,
                PrecisionGraph.NodeKind.INTERSECTION,
                PrecisionGraph.NodeKind.SUBTRACT_SET,
                PrecisionGraph.NodeKind.ENTITY_POSITION
        )) {
            assertFalse(catalog.entry(PrecisionProgramNodeIds.id(kind)).visible(), kind.name());
            assertNotNull(PrecisionProgramAliases.legacy(kind));
        }
        assertFalse(catalog.entry(PrecisionProgramNodeIds.id(
                PrecisionGraph.NodeKind.CASTER)).visible());
        assertTrue(catalog.entry(CommonProgramNodeIds.CASTER).visible());
        assertTrue(catalog.entry(CommonProgramNodeIds.LOOK_TARGET).visible());
        var controlledRoster = catalog.entry(PrecisionProgramNodeIds.id(
                PrecisionGraph.NodeKind.ROSTER));
        assertTrue(controlledRoster.categoryRestricted());
        assertEquals(PrecisionProgramNodeCatalog.CONTROL,
                controlledRoster.exclusiveCategory().orElseThrow());
        var commonTargetQuery = catalog.entry(CommonProgramNodeIds.ENTITIES_AROUND);
        assertFalse(commonTargetQuery.categoryRestricted());
        assertTrue(commonTargetQuery.exclusiveCategory().isEmpty());
    }
}
