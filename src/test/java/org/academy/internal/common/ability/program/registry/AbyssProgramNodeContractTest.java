package org.academy.internal.common.ability.program.registry;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import org.academy.api.common.ability.program.ProgramDiagnosticCode;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.api.common.ability.program.ProgramPortDefinition;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramCapabilities;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Freezes the added action independently of the unchanged 342-node inventory. */
class AbyssProgramNodeContractTest {
    private static final Path CONTRACT = Path.of("validation/precision_nodes/node_additions_abyss_2026_11_07.json");

    @Test
    void explicitActionContractRetainsTheOriginalInventoryAndSingleStableIdentifier() throws Exception {
        var addition = read(CONTRACT);
        var legacyPath = Path.of(addition.get("legacy_inventory").getAsString());
        assertEquals(addition.get("legacy_inventory_sha256").getAsString(),
                HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(Files.readAllBytes(legacyPath))));
        var legacy = read(legacyPath);
        assertEquals(342, legacy.get("unique_registered_ids").getAsInt());
        assertEquals(342, addition.get("legacy_unique_registered_ids").getAsInt());
        assertEquals(1, addition.getAsJsonArray("nodes").size());
        assertEquals(AcceleratorProgramNodeIds.SEPARATE_ENTITY.toString(), nodeContract().get("id").getAsString());
        for (var row : legacy.getAsJsonArray("nodes")) {
            assertNotEquals(AcceleratorProgramNodeIds.SEPARATE_ENTITY.toString(),
                    row.getAsJsonObject().get("id").getAsString());
        }
    }

    @Test
    void actionCategoryScopePortsDefaultsAndExecutorMatchTheExplicitContract() throws IOException {
        var expected = nodeContract();
        var id = AcceleratorProgramNodeIds.SEPARATE_ENTITY;
        var actualCategories = DeclaredProgramDefinitionFixture.all().stream()
                .filter(definition -> definition.editorCatalog().entry(id) != null)
                .map(definition -> definition.category().toString()).collect(Collectors.toSet());
        assertEquals(strings(expected.getAsJsonArray("categories")), actualCategories);
        var definition = DeclaredProgramDefinitionFixture.require(AcceleratorProgramNodeCatalog.ACCELERATOR);
        var entry = definition.editorCatalog().entry(id);
        assertNotNull(entry);
        assertEquals(expected.get("visible").getAsBoolean(), entry.visible());
        assertEquals(expected.get("schema_version").getAsInt(), entry.type().schemaVersion());
        assertEquals(expected.get("role").getAsString(), entry.type().role().name());
        assertEquals(expected.get("purity").getAsString(), entry.type().purity().name());
        assertEquals(strings(expected.getAsJsonArray("allowed_categories")),
                entry.type().scope().allowedCategories().stream().map(Object::toString).collect(Collectors.toSet()));
        assertEquals(strings(expected.getAsJsonArray("required_capabilities")),
                entry.type().scope().requiredCapabilities().stream().map(Object::toString).collect(Collectors.toSet()));
        assertEquals(expected.get("default_configuration"), entry.defaultConfiguration());
        assertSame(entry.type(), definition.nodeLookup().find(id));
        assertSame(AcceleratorProgramNodeCatalog.INSTANCE.find(id), entry.type());
        assertEquals(expected.get("executor_present").getAsBoolean(), definition.executors().find(id) != null);
        assertPorts(expected.getAsJsonArray("inputs"), entry.defaultSchema().inputs());
        assertPorts(expected.getAsJsonArray("outputs"), entry.defaultSchema().outputs());
        assertEmptyConfigurationCodec(entry.type());
    }

    @Test
    void compilerRequiresCrossingTheAbyssCapabilityForTheNewAction() {
        var category = AcceleratorProgramNodeCatalog.ACCELERATOR;
        var definition = DeclaredProgramDefinitionFixture.require(category);
        var graph = new ProgramGraph(List.of(
                new ProgramGraph.Node(0, BaseAbilityProgramDefinition.entryId(category), 1, new JsonObject()),
                new ProgramGraph.Node(1, AcceleratorProgramNodeIds.CASTER, 1, new JsonObject()),
                new ProgramGraph.Node(2, AcceleratorProgramNodeIds.SEPARATE_ENTITY, 1, new JsonObject())
        ), List.of(
                new ProgramGraph.Edge(new ProgramGraph.Endpoint(0, "flow"), new ProgramGraph.Endpoint(2, "flow")),
                new ProgramGraph.Edge(new ProgramGraph.Endpoint(1, "entity"), new ProgramGraph.Endpoint(2, "entity"))
        ));
        var denied = definition.compile(graph, Set.of());
        assertFalse(denied.valid());
        assertTrue(denied.diagnostics().stream().anyMatch(diagnostic ->
                diagnostic.code() == ProgramDiagnosticCode.CAPABILITY_MISSING));
        var accepted = definition.compile(graph, Set.of(AcceleratorProgramCapabilities.SEPARATE_ENTITY));
        assertTrue(accepted.valid(), () -> accepted.diagnostics().toString());
    }

    private static <C> void assertEmptyConfigurationCodec(ProgramNodeType<C> type) {
        var empty = new JsonObject();
        C decoded = type.configurationCodec().parse(JsonOps.INSTANCE, empty).getOrThrow();
        assertEquals(empty, type.configurationCodec().encodeStart(JsonOps.INSTANCE, decoded).getOrThrow());
        assertEquals(List.of(), type.configurationPorts(decoded));
        assertTrue(ProgramCompilationCache.immutableConfiguration(decoded, 0));
    }

    private static void assertPorts(JsonArray expected, List<ProgramPortDefinition> actual) {
        assertEquals(expected.size(), actual.size());
        for (int index = 0; index < expected.size(); index++) {
            var row = expected.get(index).getAsJsonObject();
            var port = actual.get(index);
            assertEquals(row.get("name").getAsString(), port.name());
            assertEquals(row.get("type").getAsString(), port.type().id().toString());
            assertEquals(row.get("required").getAsBoolean(), port.required());
            assertEquals(row.get("max_connections").getAsInt(), port.maxConnections());
        }
    }

    private static Set<String> strings(JsonArray values) {
        return values.asList().stream().map(value -> value.getAsString()).collect(Collectors.toSet());
    }

    private static JsonObject nodeContract() throws IOException {
        return read(CONTRACT).getAsJsonArray("nodes").get(0).getAsJsonObject();
    }

    private static JsonObject read(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
