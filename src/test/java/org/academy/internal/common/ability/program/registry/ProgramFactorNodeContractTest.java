package org.academy.internal.common.ability.program.registry;

import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.internal.client.ability.program.ProgramConfigurationOptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class ProgramFactorNodeContractTest {
    static final Set<Identifier> IDS = List.of(
            "value/empty_factor", "value/factor_pack", "value/factor_unpack",
            "collection/factor_empty", "collection/factor_single", "collection/factor_add",
            "collection/factor_exclude", "collection/factor_union", "collection/factor_intersection",
            "collection/factor_difference", "collection/factor_at", "collection/factor_foreach",
            "collection/factor_random", "collection/factor_nearest_point", "collection/factor_nearest_ray",
            "collection/factor_sort_point", "collection/factor_sort_ray", "value/pi", "value/e", "query/dimension_id",
            "state/factor_sample", "logic/factor_select", "query/factor_variable", "query/factor_shared_variable",
            "action/factor_variable_set", "action/factor_variable_clear",
            "action/factor_shared_variable_set", "action/factor_shared_variable_clear",
            "action/chat_text", "action/chat_prefix", "action/silence_errors",
            "action/cast_skill", "flow/resource_threshold", "flow/skill_trigger",
            "query/package_arguments", "flow/package_route", "flow/package_return", "action/package_call", "query/package_call",
            "action/relative_teleport", "action/factor_block_item_teleport", "action/factor_structure_teleport",
            "action/factor_airflow_push", "action/destroy_projectile", "action/factor_current_recharge",
            "action/darkmatter_construct", "action/darkmatter_tune", "action/darkmatter_collect",
            "action/darkmatter_settle", "query/darkmatter_entanglement",
            "action/offset_attention", "action/mental_attack", "action/disarm", "action/mental_enroll",
            "action/mental_stupor", "action/mental_impression", "action/mental_filter", "action/mental_release",
            "action/mental_mining", "action/mental_farming",
            "flow/jump", "flow/end_run", "action/accelerator_center_motion", "action/aeromanip_center_motion",
            "action/electromaster_center_motion", "query/factor_look_target", "query/factor_raycast",
            "query/factor_nearby", "query/factor_darkmatter_nearby", "filter/darkmatter_factor",
            "filter/hostile_factor", "query/factor_entity_exists", "query/factor_block_exists", "query/factor_block_data",
            "query/factor_entity_data", "filter/factor_block_hardness", "collection/factor_sort_entity_data",
            "logic/key_down", "filter/factor_distance", "query/text_to_factor", "logic/text_divide",
            "query/threat_projectiles", "query/reflected_projectiles", "filter/reflected_factor", "filter/magnetic_factor",
            "filter/chargeable_factor", "query/factor_chargeable_nearby", "query/factor_magnetic_nearby",
            "action/factor_vector_push", "action/factor_magnetic_push", "filter/factor_spatial_immunity",
            "query/factor_last_attacked", "spatial/factor_vector_operation", "spatial/factor_vector_distance",
            "spatial/factor_direction_between", "spatial/factor_vector_reverse", "spatial/factor_vector_normalize",
            "logic/factor_vector_compare", "logic/factor_arithmetic", "logic/factor_numeric_compare",
            "value/random_factor_number", "collection/factor_limit", "filter/factor_entity_type",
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
                    assertEquals(!packageNode && entry.type().scope().allowsCategory(definition.category()),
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
    void bridgesUseFixedPortsForTheirSelectedKind() {
        var catalog = AbilityProgramDefinitions.all().iterator().next().editorCatalog();
        for (var id : List.of(id("value/factor_pack"), id("value/factor_unpack"))) {
            var entry = catalog.entry(id);
            var options = ProgramConfigurationOptions.options(entry, "kind",
                    entry.defaultConfiguration().getAsJsonObject().get("kind"));
            assertEquals(16, options.size());
            for (var option : options) {
                var config = entry.defaultConfiguration().getAsJsonObject().deepCopy();
                config.add("kind", option.value());
                var schema = catalog.schema(id, config);
                assertNotNull(schema, config.toString());
                assertTrue(schema.input("kind").isEmpty());
            }
        }
        assertTrue(ProgramValueTypes.canConnect(ProgramValueTypes.FACTOR_COLLECTION, ProgramValueTypes.FACTOR));
        assertFalse(ProgramValueTypes.canConnect(ProgramValueTypes.FACTOR, ProgramValueTypes.WORLD_POSITION));
        assertFalse(ProgramValueTypes.canConnect(ProgramValueTypes.ENTITY_REFERENCE, ProgramValueTypes.FACTOR));
    }

    private static Identifier id(String path) {
        return AcademyCraft.academy("program/core/" + path);
    }
}
