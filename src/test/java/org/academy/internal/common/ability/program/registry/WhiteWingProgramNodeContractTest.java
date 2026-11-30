package org.academy.internal.common.ability.program.registry;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramCapabilities;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class WhiteWingProgramNodeContractTest {
    private static final Path CONTRACT = Path.of("validation/precision_nodes/node_additions_white_wing_2026_11_07.json");

    @Test
    void threeExplicitContractsPreserveTheFrozenLegacyInventoryAndMatchLiveSchemas() throws Exception {
        var additions = JsonParser.parseString(Files.readString(CONTRACT)).getAsJsonObject();
        var baseline = Path.of(additions.get("legacy_inventory").getAsString());
        assertEquals(additions.get("legacy_inventory_sha256").getAsString(),
                HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(Files.readAllBytes(baseline))));
        assertEquals(342, additions.get("legacy_unique_registered_ids").getAsInt());
        var legacy = JsonParser.parseString(Files.readString(baseline)).getAsJsonObject();
        var legacyIds = legacy.getAsJsonArray("nodes").asList().stream()
                .map(row -> row.getAsJsonObject().get("id").getAsString()).collect(Collectors.toSet());
        var expectedIds = Set.of(AcceleratorProgramNodeIds.WING_SWEEP,
                AcceleratorProgramNodeIds.WING_DASH, AcceleratorProgramNodeIds.GUARD_ENTITY);
        var seen = new java.util.HashSet<Identifier>();
        var definition = DeclaredProgramDefinitionFixture.require(AcceleratorProgramNodeCatalog.ACCELERATOR);
        for (var value : additions.getAsJsonArray("nodes")) {
            var row = value.getAsJsonObject();
            var id = Identifier.parse(row.get("id").getAsString());
            assertTrue(seen.add(id));
            assertFalse(legacyIds.contains(id.toString()));
            var entry = definition.editorCatalog().entry(id);
            assertNotNull(entry);
            assertEquals(row.get("visible").getAsBoolean(), entry.visible());
            assertEquals(row.get("schema_version").getAsInt(), entry.type().schemaVersion());
            assertEquals(row.get("role").getAsString(), entry.type().role().name());
            assertEquals(row.get("purity").getAsString(), entry.type().purity().name());
            assertEquals(strings(row.getAsJsonArray("categories")), DeclaredProgramDefinitionFixture.all().stream()
                    .filter(category -> category.editorCatalog().entry(id) != null)
                    .map(category -> category.category().toString()).collect(Collectors.toSet()));
            assertEquals(strings(row.getAsJsonArray("allowed_categories")), entry.type().scope().allowedCategories()
                    .stream().map(Object::toString).collect(Collectors.toSet()));
            assertEquals(strings(row.getAsJsonArray("required_capabilities")), entry.type().scope().requiredCapabilities()
                    .stream().map(Object::toString).collect(Collectors.toSet()));
            assertEquals(row.get("executor_present").getAsBoolean(), definition.executors().find(id) != null);
            assertSame(AcceleratorProgramNodeCatalog.INSTANCE.find(id), definition.nodeLookup().find(id));
            boolean guard = id.equals(AcceleratorProgramNodeIds.GUARD_ENTITY);
            if (guard) {
                assertEquals(row.get("default_configuration"), entry.defaultConfiguration());
            } else {
                assertEquals(1.0f, entry.defaultConfiguration().getAsJsonObject().get("power").getAsFloat());
                var power = entry.defaultSchema().input("power").orElseThrow();
                assertEquals(org.academy.api.common.ability.program.ProgramValueTypes.FLOAT, power.type());
                assertFalse(power.required());
            }
            for (var language : List.of("zh_cn", "en_us")) {
                var resource = Path.of("src/main/resources/assets/academy/lang/" + language + ".json");
                var labels = JsonParser.parseString(Files.readString(resource)).getAsJsonObject();
                assertTrue(labels.has(entry.translationKey()), language + " missing node name " + id);
                assertFalse(labels.get(entry.translationKey()).getAsString().isBlank());
                assertTrue(labels.has(entry.descriptionTranslationKey()), language + " missing node description " + id);
                assertFalse(labels.get(entry.descriptionTranslationKey()).getAsString().isBlank());
                for (var port : entry.defaultSchema().inputs()) assertTrue(labels.has(entry.portTranslationKey(port.name())));
                for (var port : entry.defaultSchema().outputs()) assertTrue(labels.has(entry.portTranslationKey(port.name())));
            }
            assertPorts(row.getAsJsonArray("inputs"), entry.defaultSchema().inputs().stream()
                    .filter(port -> !port.name().equals("power")).toList());
            assertPorts(row.getAsJsonArray("outputs"), entry.defaultSchema().outputs());
            if (guard) assertEmptyConfiguration(entry.type());
        }
        assertEquals(expectedIds, seen);
    }

    @Test
    void everyActionRequiresWhiteWingCapabilityAndGuardRequiresAnEntityCollection() {
        var category = AcceleratorProgramNodeCatalog.ACCELERATOR;
        var definition = DeclaredProgramDefinitionFixture.require(category);
        for (var id : List.of(AcceleratorProgramNodeIds.WING_SWEEP,
                AcceleratorProgramNodeIds.WING_DASH, AcceleratorProgramNodeIds.GUARD_ENTITY)) {
            var nodes = List.of(
                    new ProgramGraph.Node(0, BaseAbilityProgramDefinition.entryId(category), 1, new JsonObject()),
                    new ProgramGraph.Node(1, id, 1, new JsonObject()),
                    new ProgramGraph.Node(2, Identifier.parse("academy:program/core/collection/factor_empty"),
                            1, new JsonObject()));
            var edges = new ArrayList<ProgramGraph.Edge>();
            edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(0, "flow"), new ProgramGraph.Endpoint(1, "flow")));
            if (id.equals(AcceleratorProgramNodeIds.GUARD_ENTITY)) {
                assertFalse(definition.compile(new ProgramGraph(nodes, edges),
                        Set.of(AcceleratorProgramCapabilities.WHITE_WING)).valid());
                edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(2, "value"), new ProgramGraph.Endpoint(1, "entities")));
            }
            var graph = new ProgramGraph(nodes, edges);
            var denied = definition.compile(graph, Set.of());
            assertFalse(denied.valid());
            assertTrue(denied.diagnostics().stream().anyMatch(diagnostic ->
                    diagnostic.code() == ProgramDiagnosticCode.CAPABILITY_MISSING));
            var accepted = definition.compile(graph, Set.of(AcceleratorProgramCapabilities.WHITE_WING));
            assertTrue(accepted.valid(), () -> accepted.diagnostics().toString());
        }
    }

    private static <C> void assertEmptyConfiguration(ProgramNodeType<C> type) {
        var empty = new JsonObject();
        var decoded = type.configurationCodec().parse(JsonOps.INSTANCE, empty).getOrThrow();
        assertEquals(empty, type.configurationCodec().encodeStart(JsonOps.INSTANCE, decoded).getOrThrow());
        assertTrue(type.configurationPorts(decoded).isEmpty());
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

    private static Set<String> strings(JsonArray array) {
        return array.asList().stream().map(value -> value.getAsString()).collect(Collectors.toSet());
    }
}
