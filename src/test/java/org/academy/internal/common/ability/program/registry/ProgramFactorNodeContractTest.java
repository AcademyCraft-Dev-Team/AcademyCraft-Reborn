package org.academy.internal.common.ability.program.registry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.internal.client.ability.program.ProgramConfigurationOptions;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.academy.internal.common.ability.program.ProgramAssertions.assertSchema;
import static org.junit.jupiter.api.Assertions.*;

class ProgramFactorNodeContractTest {
    static final Set<Identifier> IDS = List.of(
            "value/empty_factor", "compat/template_factor",
            "collection/factor_empty", "collection/factor_single", "collection/factor_add",
            "collection/factor_exclude", "collection/factor_union", "collection/factor_intersection",
            "collection/factor_difference", "collection/factor_at", "collection/factor_foreach",
            "collection/factor_random", "collection/factor_nearest_point", "collection/factor_nearest_ray",
            "collection/factor_sort_point", "collection/factor_sort_ray", "value/pi", "value/e", "query/dimension_id",
            "state/factor_sample", "logic/factor_select", "query/factor_variable", "query/factor_shared_variable",
            "action/factor_variable_set", "action/factor_variable_clear",
            "action/factor_shared_variable_set", "action/factor_shared_variable_clear",
            "action/chat_text", "action/chat_prefix", "action/silence_errors", "action/mute",
            "action/cast_skill", "flow/resource_threshold", "flow/skill_trigger",
            "query/package_arguments", "flow/package_route", "flow/package_return", "action/package_call", "query/package_call",
            "action/relative_teleport",
            "action/throw_held_block", "action/vector_kinetic_strike", "action/darkmatter_contact_thrust", "action/spatial_impact",
            "action/compressed_air_platform",
            "action/factor_airflow_push", "action/destroy_projectile", "action/factor_current_recharge",
            "action/darkmatter_construct", "action/darkmatter_tune", "action/darkmatter_collect",
            "action/darkmatter_settle", "query/darkmatter_entanglement",
            "action/offset_attention", "action/mental_attack", "action/disarm", "action/mental_enroll",
            "action/mental_stupor", "action/mental_impression", "action/mental_filter", "action/mental_release",
            "action/mental_mining", "action/mental_farming", "action/mental_equip", "action/mental_build", "action/mental_area_attack",
            "query/crosshair_region", "query/mental_work_order", "query/mental_role_rosters",
            "flow/jump", "flow/end_run", "action/accelerator_center_motion", "action/aeromanip_center_motion",
            "action/electromaster_center_motion", "query/factor_look_target", "query/factor_raycast",
            "query/factor_nearby", "query/factor_darkmatter_nearby", "filter/darkmatter_factor",
            "query/factor_to_text", "query/text_concat", "query/factor_box_targets",
            "filter/hostile_factor", "query/factor_entity_exists", "query/factor_block_exists", "query/factor_block_data",
            "query/factor_entity_data", "filter/factor_block_hardness", "collection/factor_sort_entity_data",
            "logic/key_down", "filter/factor_distance", "query/text_to_factor", "logic/text_split", "logic/text_cut",
            "flow/trigger/owned_projectile", "query/latest_owned_projectile",
            "query/threat_projectiles", "query/reflected_projectiles", "filter/reflected_factor", "filter/magnetic_factor",
            "filter/chargeable_factor", "query/factor_chargeable_nearby", "query/factor_magnetic_nearby",
            "action/factor_vector_push", "action/factor_magnetic_push", "filter/factor_spatial_immunity",
            "query/factor_last_attacked", "spatial/factor_vector_operation", "spatial/factor_vector_distance",
            "spatial/factor_direction_between", "spatial/factor_vector_reverse", "spatial/factor_vector_normalize",
            "logic/factor_vector_compare", "logic/factor_arithmetic", "logic/factor_numeric_compare",
            "value/random_factor_number", "collection/factor_limit", "collection/factor_count",
            "collection/factor_size_compare", "filter/factor_entity_type",
            "filter/factor_health", "filter/factor_max_health", "filter/factor_block_tag"
    ).stream().map(ProgramFactorNodeContractTest::id).collect(Collectors.toUnmodifiableSet());

    @Test
    void factorNodesHaveValidDefaultsAndTranslationsInEveryCategory() throws IOException {
        for (var language : List.of("en_us", "zh_cn")) {
            var translations = JsonParser.parseString(Files.readString(
                    Path.of("src/main/resources/assets/academy/lang", language + ".json"))).getAsJsonObject();
            for (var definition : AbilityProgramDefinitions.all()) {
                for (var id : IDS) {
                    var entry = definition.editorCatalog().entry(id);
                    assertNotNull(entry, id.toString());
                    var packageNode = org.academy.internal.common.ability.program.ProgramPackageNodes.isBoundary(id)
                            || org.academy.internal.common.ability.program.ProgramPackageNodes.isCall(id);
                    var retired = Set.of(id("action/vector_kinetic_strike"), id("action/factor_airflow_push")).contains(id);
                    assertEquals(!packageNode && !retired && entry.type().scope().allowsCategory(definition.category()),
                            entry.visible(), id.toString());
                    assertSame(entry.type(), definition.nodeLookup().find(id), id.toString());
                    assertNotNull(definition.executors().find(id), id.toString());
                    var schema = entry.defaultSchema();
                    assertNotNull(schema, id.toString());
                    var translation = "screen.academy.program.node." + id.getPath()
                            .substring("program/core/".length()).replace('/', '.');
                    assertTrue(translations.has(translation), translation);
                    assertTrue(translations.has(translation + ".description"), translation);
                }
            }
        }
    }

    @Test
    void relativeTeleportDistinguishesNewNodesFromLegacyGraphs() {
        var catalog = AbilityProgramDefinitions.require(AcademyCraft.academy("teleport")).editorCatalog();
        var id = CommonProgramNodeIds.RELATIVE_TELEPORT;
        var entry = catalog.entry(id);
        assertNotNull(entry);
        var defaults = entry.defaultConfiguration().getAsJsonObject();
        assertEquals("target", defaults.get("mode").getAsString());
        assertEquals(List.of("target", "caster"), ProgramConfigurationOptions.options(entry, "mode", defaults.get("mode"))
                .stream().map(option -> option.value().getAsString()).toList());
        var legacy = new JsonObject();
        var legacyConfig = catalog.normalizeConfiguration(id, legacy);
        assertNotNull(legacyConfig);
        assertEquals("caster", legacyConfig.getAsJsonObject().get("mode").getAsString());
        assertEquals(catalog.schema(id, legacy), catalog.schema(id, defaults));
        legacy.addProperty("group_mode", true);
        var groupConfig = catalog.normalizeConfiguration(id, legacy);
        assertNotNull(groupConfig);
        var normalized = groupConfig.getAsJsonObject();
        assertEquals("caster", normalized.get("mode").getAsString());
        assertTrue(normalized.get("group_mode").getAsBoolean());
        normalized.addProperty("mode", "target");
        assertEquals(ProgramValueTypes.FACTOR_COLLECTION, assertSchema(catalog, id, normalized).input("target").orElseThrow().type());
        normalized.addProperty("mode", "unknown");
        assertNull(catalog.schema(id, normalized));
    }

    @Test
    void vectorThrowKeepsLegacyPositionWiresAndOffersDirectionalDistance() {
        var catalog = AbilityProgramDefinitions.require(AcademyCraft.academy("accelerator")).editorCatalog();
        var id = CommonProgramNodeIds.THROW_HELD_BLOCK;
        var json = new JsonObject();
        json.addProperty("impact_damage", true);
        var position = catalog.schema(id, json);
        assertNotNull(position);
        assertEquals(ProgramValueTypes.VECTOR, position.input("position").orElseThrow().type());
        assertTrue(position.input("distance").isEmpty());
        var entry = catalog.entry(id);
        assertNotNull(entry);
        assertEquals(2, ProgramConfigurationOptions.options(entry, "mode",
                entry.defaultConfiguration().getAsJsonObject().get("mode")).size());
        json.addProperty("mode", "direction_distance");
        var ray = catalog.schema(id, json);
        assertNotNull(ray);
        assertTrue(ray.input("position").isEmpty());
        assertEquals(ProgramValueTypes.VECTOR, ray.input("direction").orElseThrow().type());
        assertTrue(ray.input("distance").orElseThrow().required());
        assertEquals(ProgramValueTypes.FLOAT, ray.input("distance").orElseThrow().type());
        json.addProperty("group_mode", true);
        assertEquals(ProgramValueTypes.FACTOR_COLLECTION, assertSchema(catalog, id, json).input("direction").orElseThrow().type());
    }

    @Test
    void legacyTemplateBridgeHasOnlyExplicitTypedPairsAndIsNotAuthorable() {
        var bridge = id("compat/template_factor");
        var pairs = java.util.Map.of(
                "block", java.util.List.of(ProgramValueTypes.BLOCK_POSITION, ProgramValueTypes.VECTOR),
                "position", java.util.List.of(ProgramValueTypes.WORLD_POSITION, ProgramValueTypes.VECTOR),
                "entities", java.util.List.of(ProgramValueTypes.ENTITY_SET, ProgramValueTypes.FACTOR_COLLECTION));
        for (var definition : AbilityProgramDefinitions.all()) {
            var entry = definition.editorCatalog().entry(bridge);
            assertNotNull(entry);
            assertEquals(org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog.PresentationStatus.RETIRED,
                    entry.presentationStatus());
            assertEquals("block", entry.defaultConfiguration().getAsJsonObject().get("kind").getAsString());
            for (var pair : pairs.entrySet()) {
                var json = new com.google.gson.JsonObject();
                json.addProperty("kind", pair.getKey());
                assertBridgePorts(entry.type(), json, pair.getValue());
            }
            var invalid = new com.google.gson.JsonObject();
            invalid.addProperty("kind", "implicit");
            assertFalse(entry.type().configurationCodec().parse(com.mojang.serialization.JsonOps.INSTANCE, invalid).result().isPresent());
        }
    }

    private static <C> void assertBridgePorts(org.academy.api.common.ability.program.ProgramNodeType<C> type,
                                          com.google.gson.JsonObject json,
                                          java.util.List<org.academy.api.common.ability.program.ProgramValueType> expected) {
        var config = type.configurationCodec().parse(com.mojang.serialization.JsonOps.INSTANCE, json).result().orElseThrow();
        var schema = type.resolvedSchema(config);
        assertEquals(expected.get(0), schema.input("value").orElseThrow().type());
        assertEquals(expected.get(1), schema.output("value").orElseThrow().type());
        assertFalse(ProgramValueTypes.canConnect(expected.get(0), expected.get(1)));
    }

    @Test
    void factorConnectionUsesConsumerTypesWithoutConversionNodes() {
        var definition = AbilityProgramDefinitions.mentalout();
        for (var id : List.of(id("value/factor_pack"), id("value/factor_unpack"))) {
            assertNull(definition.editorCatalog().entry(id));
            assertNull(definition.nodeLookup().find(id));
            assertNull(definition.executors().find(id));
        }
        assertTrue(ProgramValueTypes.canConnect(ProgramValueTypes.FACTOR_COLLECTION, ProgramValueTypes.FACTOR));
        assertTrue(ProgramValueTypes.canConnect(ProgramValueTypes.VECTOR, ProgramValueTypes.FACTOR));
        assertTrue(ProgramValueTypes.canConnect(ProgramValueTypes.FACTOR, ProgramValueTypes.VECTOR));
        assertFalse(ProgramValueTypes.canConnect(ProgramValueTypes.FACTOR, ProgramValueTypes.WORLD_POSITION));
        assertFalse(ProgramValueTypes.canConnect(ProgramValueTypes.ENTITY_REFERENCE, ProgramValueTypes.FACTOR));
    }

    @TestFactory
    List<DynamicTest> everyAuthorableActionCompilesWithFactorPortsInItsOfferedModes() {
        var tests = new ArrayList<DynamicTest>();
        for (var definition : AbilityProgramDefinitions.all()) {
            var catalog = definition.editorCatalog();
            var actions = catalog.entries().stream().filter(entry -> entry.type().role() == ProgramNodeRole.ACTION
                    && entry.presentationStatus() == ProgramEditorNodeCatalog.PresentationStatus.AVAILABLE).toList();
            assertFalse(actions.isEmpty(), definition.category().toString());
            for (var action : actions) {
                var defaults = action.defaultConfiguration().getAsJsonObject();
                var modes = new LinkedHashSet<JsonObject>();
                modes.add(defaults);
                for (var field : defaults.entrySet()) {
                    for (var option : ProgramConfigurationOptions.options(action, field.getKey(), field.getValue())) {
                        var mode = defaults.deepCopy();
                        mode.add(field.getKey(), option.value());
                        modes.add(mode);
                    }
                }
                for (var mode : modes) {
                    tests.add(DynamicTest.dynamicTest(definition.category() + " / " + action.id() + " " + mode,
                            () -> assertActionWiring(definition, action, mode)));
                }
            }
        }
        return tests;
    }

    private static void assertActionWiring(AbilityProgramDefinition definition,
                                           ProgramEditorNodeCatalog.Entry action, JsonObject mode) {
        var catalog = definition.editorCatalog();
        var schema = catalog.schema(action.id(), mode);
        assertNotNull(schema, "Invalid offered action configuration");
        assertSame(action.type(), definition.nodeLookup().find(action.id()));
        assertNotNull(definition.executors().find(action.id()));
        var sources = Map.of(
                ProgramValueTypes.VECTOR, CommonProgramNodeIds.VECTOR_CONSTRUCT,
                ProgramValueTypes.FLOAT, CommonProgramNodeIds.FLOAT_CONSTANT,
                ProgramValueTypes.BOOLEAN, CommonProgramNodeIds.BOOLEAN_CONSTANT,
                ProgramValueTypes.TEXT, CommonProgramNodeIds.TEXT_CONSTANT,
                ProgramValueTypes.FACTOR, id("value/empty_factor"),
                ProgramValueTypes.FACTOR_COLLECTION, id("collection/factor_empty"));
        var entry = catalog.entries().stream().filter(node -> node.type().role() == ProgramNodeRole.ENTRY)
                .findFirst().orElseThrow();
        var nodes = new ArrayList<ProgramGraph.Node>();
        var edges = new ArrayList<ProgramGraph.Edge>();
        nodes.add(new ProgramGraph.Node(0, entry.id(), entry.type().schemaVersion(), entry.defaultConfiguration()));
        nodes.add(new ProgramGraph.Node(1, action.id(), action.type().schemaVersion(), mode));
        for (var port : schema.inputs()) {
            ProgramGraph.Endpoint from;
            if (port.type().equals(ProgramValueTypes.FLOW)) {
                from = new ProgramGraph.Endpoint(0, "flow");
            } else {
                var sourceId = sources.get(port.type());
                assertNotNull(sourceId, "Legacy input type on " + port.name());
                var source = catalog.entry(sourceId);
                assertNotNull(source);
                var output = source.defaultSchema().outputs().stream().filter(p -> p.type().equals(port.type()))
                        .findFirst().orElseThrow();
                from = new ProgramGraph.Endpoint(nodes.size(), output.name());
                nodes.add(new ProgramGraph.Node(nodes.size(), sourceId, source.type().schemaVersion(),
                        source.defaultConfiguration()));
            }
            edges.add(new ProgramGraph.Edge(from, new ProgramGraph.Endpoint(1, port.name())));
        }
        for (var port : schema.outputs()) {
            assertTrue(port.type().equals(ProgramValueTypes.FLOW) || sources.containsKey(port.type()),
                    "Legacy output type on " + port.name());
        }
        var result = definition.compile(new ProgramGraph(nodes, edges), action.type().scope().requiredCapabilities());
        assertTrue(result.valid(), () -> result.diagnostics().toString());
    }

    @Test
    void compatibleLegacyScalarsAndCollectionsArriveAsTheirAdvertisedType() {
        var tag = new ProgramTag(Identifier.withDefaultNamespace("logs"));
        assertEquals(new ProgramValue<>(ProgramValueTypes.TEXT, "#minecraft:logs"), ProgramValueTypes.bindFactor(
                new ProgramValue<>(ProgramValueTypes.TAG, tag), ProgramValueTypes.TEXT));
        assertEquals(new ProgramValue<>(ProgramValueTypes.FLOAT, -7.0), ProgramValueTypes.bindFactor(
                new ProgramValue<>(ProgramValueTypes.INTEGER, -7), ProgramValueTypes.FLOAT));
        var collection = new ProgramFactor.Collection(List.of(new ProgramFactor.Numeric(1)));
        assertEquals(new ProgramValue<>(ProgramValueTypes.FACTOR, collection), ProgramValueTypes.bindFactor(
                new ProgramValue<>(ProgramValueTypes.FACTOR_COLLECTION, collection), ProgramValueTypes.FACTOR));
    }

    private static Identifier id(String path) {
        return AcademyCraft.academy("program/core/" + path);
    }
}
