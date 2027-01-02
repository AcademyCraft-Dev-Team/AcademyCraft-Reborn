package org.academy.addon;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.migration.PrecisionProgramAliases;
import org.academy.api.common.ability.program.precision.PrecisionGraph;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeIds;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;
import static org.academy.AcademyPresentation.PROGRAM_EDITORS;
import static org.academy.AcademyServices.PROGRAM_CATALOGS;
import static org.academy.AcademyServices.PROGRAM_RUNTIME;
import static org.academy.addon.program.AddonProgramFixture.assertEntry;
import static org.junit.jupiter.api.Assertions.*;

class AddonAbilityProgramDefinitionTest {
    private static int precisionOptions(PrecisionGraph.NodeKind kind) {
        var catalog = PROGRAM_CATALOGS.precision().editorCatalog();
        return PROGRAM_EDITORS.options(
                assertEntry(catalog, PrecisionProgramNodeIds.id(kind)),
                "parameter", new JsonPrimitive(kind.defaultParameter())).size();
    }

    @BeforeAll
    static void registerPrograms() {
        AddonPrograms.setup();
    }

    @Test
    void packagedBindingsResolveToRegisteredNodesAndCategoryColors() throws IOException {
        var bindings = new Properties();
        try (var stream = getClass().getResourceAsStream("/META-INF/academy/program-bindings.properties")) {
            assertNotNull(stream);
            bindings.load(stream);
        }
        assertEquals(Set.of(
                "category.control", "category.construction", "accent.mentalout", "accent.darkmatter", "form.translation",
                "node.nearby", "node.filter", "node.link", "node.construct", "node.thrust", "node.tune", "node.collect",
                "node.settle", "node.phase", "node.strike", "node.field", "node.dismantle", "node.summon"
        ), bindings.stringPropertyNames());
        assertEquals(0xFFFFB83D, ProgramBindings.accent(ProgramBindings.CONTROL, 0));
        assertEquals(0xFFF4F6F7, ProgramBindings.accent(ProgramBindings.CONSTRUCTION, 0));
        for (var key : bindings.stringPropertyNames()) {
            if (!key.startsWith("node.")) continue;
            var name = key.substring("node.".length());
            assertEquals(bindings.getProperty(key), ProgramBindings.node(name));
            var id = AcademyCraft.academy(ProgramBindings.path(name));
            assertTrue(PROGRAM_CATALOGS.all().stream().anyMatch(definition -> definition.nodeLookup().find(id) != null),
                    () -> key + " does not resolve to a registered node: " + id);
        }
    }

    @Test
    void addonProgramsHaveClientAndServerRoutes() {
        for (var category : List.of(AcademyCraft.academy("darkmatter"), AcademyCraft.academy("mentalout"))) {
            assertTrue(PROGRAM_RUNTIME.isSupportedCategory(category));
            assertTrue(PROGRAM_EDITORS.isSupportedCategoryId(category));
        }
    }

    @Test
    void precisionOptionsRetainAllChoices() {
        assertEquals(7, precisionOptions(PrecisionGraph.NodeKind.ABILITY_SUPPORTED));
        assertEquals(2, precisionOptions(PrecisionGraph.NodeKind.SORT_BY_DISTANCE));
        assertEquals(8, precisionOptions(PrecisionGraph.NodeKind.TYPE_FILTER));
    }

    @Test
    void mentaloutDefinitionComposesCategoryAndCommonRuntimeLayers() {
        var definition = PROGRAM_CATALOGS.precision();

        assertEquals(PrecisionProgramNodeCatalog.CONTROL, definition.category());
        assertEquals(ProgramLimits.DEFAULT, definition.limits());
        assertSame(
                PrecisionProgramNodeCatalog.INSTANCE.find(PrecisionProgramNodeIds.ON_CAST),
                definition.nodeLookup().find(PrecisionProgramNodeIds.ON_CAST)
        );
        assertSame(
                PROGRAM_CATALOGS.commonNode(CommonProgramNodeIds.BOOLEAN_CONSTANT),
                definition.nodeLookup().find(CommonProgramNodeIds.BOOLEAN_CONSTANT)
        );
        assertNotNull(definition.executors().find(CommonProgramNodeIds.BOOLEAN_CONSTANT));
        assertNotNull(definition.executors().find(
                PrecisionProgramNodeIds.id(PrecisionGraph.NodeKind.CASTER)));
        var expected = new HashSet<>(PROGRAM_CATALOGS.commonTypes().keySet());
        expected.addAll(PROGRAM_CATALOGS.precision().categoryNodeTypes().keySet());
        for (var source : PROGRAM_CATALOGS.all()) {
            source.categoryNodeTypes().forEach((id, type) -> {
                if (type instanceof ProgramRuntime.FactorNode<?>) expected.add(id);
            });
        }
        List.copyOf(expected).stream().map(PROGRAM_CATALOGS::variant)
                .filter(Objects::nonNull).forEach(expected::add);
        assertEquals(expected, definition.editorCatalog().entries().stream()
                .map(ProgramCatalogs.Entry::id).collect(Collectors.toSet()));
    }

    @Test
    void foreignFactorsRemainReadableButCannotBeExecuted() {
        var checked = 0;
        for (var source : PROGRAM_CATALOGS.all()) {
            for (var node : source.categoryNodeTypes().entrySet()) {
                if (!(node.getValue() instanceof ProgramRuntime.FactorNode<?> factor)) continue;
                for (var definition : PROGRAM_CATALOGS.all()) {
                    if (factor.scope().allowsCategory(definition.category())) continue;
                    var entry = definition.editorCatalog().entry(node.getKey());
                    assertNotNull(entry);
                    assertFalse(entry.visible());
                    assertEquals(ProgramCatalogs.PresentationStatus.COMPATIBILITY, entry.presentationStatus());
                    assertSame(factor, definition.nodeLookup().find(node.getKey()));
                    assertNull(definition.executors().find(node.getKey()));
                    var graph = new ProgramGraph(List.of(new ProgramGraph.Node(
                            1, node.getKey(), factor.schemaVersion(), entry.defaultConfiguration())), List.of());
                    var result = definition.compile(graph, factor.scope().requiredCapabilities());
                    assertFalse(result.valid());
                    assertTrue(result.diagnostics().stream().anyMatch(diagnostic ->
                            diagnostic.code() == ProgramDiagnosticCode.CATEGORY_MISMATCH));
                    checked++;
                }
            }
        }
        assertTrue(checked > 0);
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

        var result = PROGRAM_CATALOGS.precision().compile(program, Set.of());

        assertFalse(result.valid());
        assertEquals(ProgramDiagnosticCode.CATEGORY_MISMATCH,
                result.diagnostics().getFirst().code());
    }

    @Test
    void definitionAppliesItsOwnStructuralLimits() {
        var definition = PROGRAM_CATALOGS.precision();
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

        var result = PROGRAM_CATALOGS.precision().compile(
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
        assertEquals(expected, PROGRAM_CATALOGS.all().stream()
                .map(ProgramCatalogs.Definition::category)
                .collect(Collectors.toSet()));

        var entryIds = new HashSet<ResourceLocation>();
        for (var category : expected) {
            var definition = PROGRAM_CATALOGS.require(category);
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
        var catalog = PROGRAM_CATALOGS.precision().editorCatalog();
        for (var kind : List.of(
                PrecisionGraph.NodeKind.SIGHT_POSITION,
                PrecisionGraph.NodeKind.ENTITY_POSITION,
                PrecisionGraph.NodeKind.DIRECTION_BETWEEN,
                PrecisionGraph.NodeKind.POSITION_OFFSET
        )) {
            assertEquals(ProgramCatalogs.Group.TARGET,
                    assertEntry(catalog, PrecisionProgramNodeIds.id(kind)).group(), kind.name());
        }
        for (var kind : List.of(
                PrecisionGraph.NodeKind.ENTITY_TO_SET,
                PrecisionGraph.NodeKind.UNION,
                PrecisionGraph.NodeKind.INTERSECTION,
                PrecisionGraph.NodeKind.SUBTRACT_SET,
                PrecisionGraph.NodeKind.ENTITY_POSITION
        )) {
            assertFalse(assertEntry(catalog, PrecisionProgramNodeIds.id(kind)).visible(), kind.name());
            assertNotNull(PrecisionProgramAliases.legacy(kind));
        }
        assertFalse(assertEntry(catalog, PrecisionProgramNodeIds.id(
                PrecisionGraph.NodeKind.CASTER)).visible());
        assertTrue(assertEntry(catalog, CommonProgramNodeIds.CASTER).visible());
        assertTrue(assertEntry(catalog, CommonProgramNodeIds.LOOK_TARGET).visible());
        var controlledRoster = assertEntry(catalog, PrecisionProgramNodeIds.id(
                PrecisionGraph.NodeKind.ROSTER));
        assertTrue(controlledRoster.categoryRestricted());
        assertEquals(PrecisionProgramNodeCatalog.CONTROL,
                controlledRoster.exclusiveCategory().orElseThrow());
        var commonTargetQuery = assertEntry(catalog, CommonProgramNodeIds.ENTITIES_AROUND);
        assertFalse(commonTargetQuery.categoryRestricted());
        assertTrue(commonTargetQuery.exclusiveCategory().isEmpty());
    }
}
