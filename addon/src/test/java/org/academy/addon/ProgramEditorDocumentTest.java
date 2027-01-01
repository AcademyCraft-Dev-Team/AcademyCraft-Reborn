package org.academy.addon;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeIds;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

import static org.academy.AcademyServices.PROGRAM_CATALOGS;
import static org.junit.jupiter.api.Assertions.*;

class ProgramEditorDocumentTest {
    @BeforeAll
    static void registerPrograms() {
        AddonPrograms.setup();
    }

    private static ProgramCatalogs.Document emptyDocument() {
        return PROGRAM_CATALOGS.document(new AbilityProgram(
                AbilityProgram.CURRENT_SCHEMA_VERSION,
                UUID.fromString("2843c840-2737-403b-8bd2-0f2ac1183d06"),
                "Editor test",
                PrecisionProgramNodeCatalog.CONTROL,
                ProgramGraph.EMPTY,
                ProgramEditorLayout.EMPTY
        ), PROGRAM_CATALOGS.precision(), Set.of());
    }

    private static ProgramGraph.Endpoint endpoint(int nodeId, String port) {
        return new ProgramGraph.Endpoint(nodeId, port);
    }

    private static JsonObject loadLanguage(String language) {
        var path = "assets/academy/lang/" + language + ".json";
        var merged = new JsonObject();
        try {
            var resources = Collections.list(ProgramEditorDocumentTest.class.getClassLoader().getResources(path));
            assertFalse(resources.isEmpty(), path);
            for (var resource : resources) {
                try (var reader = new InputStreamReader(resource.openStream(), StandardCharsets.UTF_8)) {
                    var pack = JsonParser.parseReader(reader).getAsJsonObject();
                    pack.entrySet().forEach(entry -> merged.add(entry.getKey(), entry.getValue()));
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return merged;
    }

    private static void collectMissing(
            JsonObject translations,
            String key,
            ArrayList<String> missing
    ) {
        if (!translations.has(key) || translations.get(key).getAsString().isBlank()) missing.add(key);
    }

    @Test
    void everyVisibleMentaloutNodeHasADecodableDefaultAndStableGroup() {
        var catalog = PROGRAM_CATALOGS.precision().editorCatalog();

        var expected = new HashSet<>(PROGRAM_CATALOGS.commonTypes().keySet());
        expected.addAll(PROGRAM_CATALOGS.precision().categoryNodeTypes().keySet());
        for (var source : PROGRAM_CATALOGS.all()) {
            source.categoryNodeTypes().forEach((id, type) -> {
                if (type instanceof ProgramRuntime.FactorNode<?>) expected.add(id);
            });
        }
        List.copyOf(expected).stream().map(PROGRAM_CATALOGS::variant)
                .filter(Objects::nonNull).forEach(expected::add);
        assertEquals(expected, catalog.entries().stream()
                .map(ProgramCatalogs.Entry::id).collect(Collectors.toSet()));
        for (var entry : catalog.entries()) {
            assertNotNull(catalog.schema(entry.id(), entry.defaultConfiguration()), entry.id().toString());
            assertFalse(entry.displayName().isBlank());
            if (entry.visible())
                assertTrue(entry.type().scope().allowsCategory(catalog.category()), entry.id().toString());
        }
    }

    @Test
    void everyBuiltInNodePortAndScopeMarkerHasEnglishAndChineseText() {
        for (var language : new String[]{"en_us", "zh_cn"}) {
            var translations = loadLanguage(language);
            var missing = new ArrayList<String>();
            for (var definition : PROGRAM_CATALOGS.all()) {
                for (var entry : definition.editorCatalog().entries()) {
                    collectMissing(translations, entry.translationKey(), missing);
                    collectMissing(translations, entry.descriptionTranslationKey(), missing);
                    for (var port : entry.defaultSchema().inputs()) {
                        collectMissing(translations, entry.portTranslationKey(port.name()), missing);
                    }
                    for (var port : entry.defaultSchema().outputs()) {
                        collectMissing(translations, entry.portTranslationKey(port.name()), missing);
                    }
                }
            }
            collectMissing(translations,
                    "screen.academy.program.node_scope.category_restricted", missing);
            collectMissing(translations,
                    "screen.academy.program.node_scope.category_specific", missing);
            assertTrue(missing.isEmpty(), language + " missing or blank: " + missing);
        }
    }

    @Test
    void buildsAValidProgramWithNamedTypedPorts() {
        var document = emptyDocument();
        document = document.addNode(PrecisionProgramNodeIds.ON_CAST, -80, 0).orElseThrow();
        document = document.addNode(CommonProgramNodeIds.BOOLEAN_CONSTANT, 0, 40).orElseThrow();
        document = document.addNode(CommonProgramNodeIds.BRANCH, 80, 0).orElseThrow();
        document = document.connect(endpoint(0, "flow"), endpoint(2, "flow")).orElseThrow();
        document = document.connect(endpoint(1, "value"), endpoint(2, "condition")).orElseThrow();

        var validation = document.validation();
        assertTrue(validation.valid(), () -> validation.diagnostics().toString());
        assertEquals(2, document.program().graph().edges().size());
    }

    @Test
    void chatMessageCanBranchAndWriteAChatStringToSharedState() {
        var document = emptyDocument();
        for (var id : List.of(
                CommonProgramNodeIds.TRIGGER_CHAT,
                CommonProgramNodeIds.CHAT_TRIGGER_MESSAGE,
                CommonProgramNodeIds.TEXT_CONSTANT,
                CommonProgramNodeIds.TEXT_COMPARE,
                CommonProgramNodeIds.BRANCH,
                CommonProgramNodeIds.SHARED_VARIABLE_SET
        )) {
            document = document.addNode(id, 0, 0).orElseThrow();
        }
        document = document.connect(endpoint(0, "flow"), endpoint(4, "flow")).orElseThrow();
        document = document.connect(endpoint(1, "text"), endpoint(3, "left")).orElseThrow();
        document = document.connect(endpoint(2, "value"), endpoint(3, "right")).orElseThrow();
        document = document.connect(endpoint(3, "result"), endpoint(4, "condition")).orElseThrow();
        document = document.connect(endpoint(4, "true"), endpoint(5, "flow")).orElseThrow();
        document = document.connect(endpoint(1, "text"), endpoint(5, "value")).orElseThrow();

        assertTrue(document.validation().valid(), document.validation().diagnostics().toString());
    }

    @Test
    void configurationAndLayoutEditsPreserveSemanticIdentity() {
        var document = emptyDocument()
                .addNode(CommonProgramNodeIds.BOOLEAN_CONSTANT, 2, 3).orElseThrow();
        var id = document.program().id();
        var configuration = new JsonObject();
        configuration.addProperty("value", true);

        document = document.configureNode(0, configuration).orElseThrow();
        document = document.moveNode(0, 48.5, -32.25).orElseThrow();

        assertEquals(id, document.program().id());
        assertTrue(document.program().graph().nodes().getFirst().configuration()
                .getAsJsonObject().get("value").getAsBoolean());
        assertEquals(new ProgramEditorLayout.NodePosition(48.5, -32.25),
                document.program().editorLayout().nodePositions().get(0));
    }

    @Test
    void translatesMultipleNodesWithoutChangingTheirRelativePositions() {
        var document = emptyDocument();
        document = document.addNode(CommonProgramNodeIds.BOOLEAN_CONSTANT, 2.0, 3.0).orElseThrow();
        document = document.addNode(CommonProgramNodeIds.BOOLEAN_NOT, 80.0, -5.0).orElseThrow();
        var programId = document.program().id();

        document = document.translateNodes(Set.of(0, 1), 12.5, -8.0).orElseThrow();

        assertEquals(programId, document.program().id());
        assertEquals(new ProgramEditorLayout.NodePosition(14.5, -5.0),
                document.program().editorLayout().nodePositions().get(0));
        assertEquals(new ProgramEditorLayout.NodePosition(92.5, -13.0),
                document.program().editorLayout().nodePositions().get(1));
    }

    @Test
    void rejectsTypeMismatchAndConnectionLimitWithoutDamagingTheDocument() {
        var document = emptyDocument();
        document = document.addNode(CommonProgramNodeIds.BOOLEAN_CONSTANT, 0, 0).orElseThrow();
        document = document.addNode(CommonProgramNodeIds.BOOLEAN_CONSTANT, 0, 40).orElseThrow();
        document = document.addNode(CommonProgramNodeIds.BOOLEAN_NOT, 80, 0).orElseThrow();
        document = document.addNode(CommonProgramNodeIds.INTEGER_ADD, 160, 0).orElseThrow();

        var mismatch = document.connect(endpoint(0, "value"), endpoint(3, "left"));
        assertFalse(mismatch.successful());
        var mismatchDiagnostic = mismatch.diagnostic();
        assertNotNull(mismatchDiagnostic);
        assertEquals(ProgramDiagnosticCode.TYPE_MISMATCH, mismatchDiagnostic.code());

        document = document.connect(endpoint(0, "value"), endpoint(2, "value")).orElseThrow();
        var occupied = document.connect(endpoint(1, "value"), endpoint(2, "value"));
        assertFalse(occupied.successful());
        var occupiedDiagnostic = occupied.diagnostic();
        assertNotNull(occupiedDiagnostic);
        assertEquals(ProgramDiagnosticCode.TOO_MANY_CONNECTIONS, occupiedDiagnostic.code());
        assertEquals(1, document.program().graph().edges().size());
    }

    @Test
    void rejectsDataCyclesButAllowsIntentionalFlowCycles() {
        var data = emptyDocument();
        data = data.addNode(CommonProgramNodeIds.BOOLEAN_NOT, 0, 0).orElseThrow();
        data = data.addNode(CommonProgramNodeIds.BOOLEAN_NOT, 80, 0).orElseThrow();
        data = data.connect(endpoint(0, "result"), endpoint(1, "value")).orElseThrow();

        var cycle = data.connect(endpoint(1, "result"), endpoint(0, "value"));
        assertFalse(cycle.successful());
        var cycleDiagnostic = cycle.diagnostic();
        assertNotNull(cycleDiagnostic);
        assertEquals(ProgramDiagnosticCode.DATA_CYCLE, cycleDiagnostic.code());

        var flow = emptyDocument();
        flow = flow.addNode(CommonProgramNodeIds.BRANCH, 0, 0).orElseThrow();
        flow = flow.addNode(CommonProgramNodeIds.BRANCH, 80, 0).orElseThrow();
        flow = flow.connect(endpoint(0, "true"), endpoint(1, "flow")).orElseThrow();
        flow = flow.connect(endpoint(1, "true"), endpoint(0, "flow")).orElseThrow();
        assertEquals(2, flow.program().graph().edges().size());
    }

    @Test
    void removingANodeAlsoRemovesItsEdgesAndEditorPosition() {
        var document = emptyDocument();
        document = document.addNode(CommonProgramNodeIds.BOOLEAN_CONSTANT, 0, 0).orElseThrow();
        document = document.addNode(CommonProgramNodeIds.BOOLEAN_NOT, 80, 0).orElseThrow();
        document = document.connect(endpoint(0, "value"), endpoint(1, "value")).orElseThrow();

        document = document.removeNode(0).orElseThrow();

        assertEquals(1, document.program().graph().nodes().size());
        assertTrue(document.program().graph().edges().isEmpty());
        assertFalse(document.program().editorLayout().nodePositions().containsKey(0));
    }

    @Test
    void removingMultipleNodesIsAtomicAndCleansAllConnectedState() {
        var document = emptyDocument();
        document = document.addNode(CommonProgramNodeIds.BOOLEAN_CONSTANT, 0, 0).orElseThrow();
        document = document.addNode(CommonProgramNodeIds.BOOLEAN_NOT, 80, 0).orElseThrow();
        document = document.addNode(CommonProgramNodeIds.BOOLEAN_NOT, 160, 0).orElseThrow();
        document = document.connect(endpoint(0, "value"), endpoint(1, "value")).orElseThrow();
        document = document.connect(endpoint(1, "result"), endpoint(2, "value")).orElseThrow();

        document = document.removeNodes(Set.of(0, 1)).orElseThrow();

        assertEquals(List.of(2), document.program().graph().nodes().stream()
                .map(ProgramGraph.Node::id).toList());
        assertTrue(document.program().graph().edges().isEmpty());
        assertEquals(Set.of(2), document.program().editorLayout().nodePositions().keySet());
    }

    @Test
    void editorPreservesTheAbilityDefinitionBudgetAcrossEdits() {
        var definition = PROGRAM_CATALOGS.precision();
        var document = emptyDocument();
        for (var index = 0; index < definition.limits().maxNodes(); index++) {
            document = document.addNode(
                    CommonProgramNodeIds.BOOLEAN_CONSTANT, index * 8.0, 0.0).orElseThrow();
        }

        var overflow = document.addNode(CommonProgramNodeIds.BOOLEAN_CONSTANT, 0.0, 16.0);

        assertFalse(overflow.successful());
        var overflowDiagnostic = overflow.diagnostic();
        assertNotNull(overflowDiagnostic);
        assertEquals(ProgramDiagnosticCode.TOO_MANY_NODES, overflowDiagnostic.code());
    }
}
