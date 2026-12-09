package org.academy.internal.common.ability.aeromanip.vfx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The aeromancer reads as "air", not "smoke", only when a bright filament layer sits on top of the
 * soft volume. These checks keep that separation from collapsing back into one low-alpha mist layer.
 */
class AeromanipVfxGraphTest {
    private static final String FILAMENT_LAYER = "trail_white";

    @Test
    void streamCarriesFastBrightFilaments() throws Exception {
        var root = load("aeromanip_mist_stream");
        assertTrue(hasCurveParameter(root, "filament_alpha"));

        var filament = spawnBlocks(root).stream()
                .filter(block -> FILAMENT_LAYER.equals(properties(block).get("layer").getAsString()))
                .findFirst().orElse(null);
        assertNotNull(filament, "stream needs a dedicated bright filament layer");
        var props = properties(filament);
        assertTrue(props.get("color").getAsString().endsWith(",0.55"));
        assertTrue(props.get("size").getAsFloat() <= 0.08f);
        assertTrue(props.get("vy").getAsFloat() >= 8f, "filaments must outrun the soft body");

        assertTrue(hasTranslucentOutput(root, FILAMENT_LAYER));
    }

    @Test
    void vortexDrawsThinSpirallingThreads() throws Exception {
        var root = load("aeromanip_mist_vortex");
        assertTrue(hasCurveParameter(root, "filament_alpha"));

        var filament = spawnBlocks(root).stream()
                .filter(block -> FILAMENT_LAYER.equals(properties(block).get("layer").getAsString()))
                .findFirst().orElse(null);
        assertNotNull(filament, "vortex needs visible spiral threads");
        var props = properties(filament);
        assertEquals("torus", props.get("shape").getAsString());
        assertTrue(props.get("half_x").getAsFloat() <= 0.06f);
        assertTrue(hasTranslucentOutput(root, FILAMENT_LAYER));
    }

    @Test
    void fieldKeepsABrightEquatorialRim() throws Exception {
        var root = load("aeromanip_mist_field");
        assertTrue(hasCurveParameter(root, "filament_alpha"));

        var filament = spawnBlocks(root).stream()
                .filter(block -> FILAMENT_LAYER.equals(properties(block).get("layer").getAsString()))
                .findFirst().orElse(null);
        assertNotNull(filament, "field needs a readable rim instead of only fog");
        assertEquals("torus", properties(filament).get("shape").getAsString());
        assertTrue(hasTranslucentOutput(root, FILAMENT_LAYER));
    }

    @Test
    void softMistStaysSubordinateToTheDirectionalDetails() throws Exception {
        for (String graph : List.of("aeromanip_mist_stream", "aeromanip_mist_field", "aeromanip_mist_vortex",
                "aeromanip_mist_burst", "aeromanip_mist_ring", "aeromanip_vacuum_sustained")) {
            var mist = load(graph).getAsJsonArray("parameters").asList().stream()
                    .map(item -> item.getAsJsonObject())
                    .filter(parameter -> "mist_alpha".equals(parameter.get("id").getAsString()))
                    .findFirst().orElseThrow();
            for (var key : mist.getAsJsonObject("default").getAsJsonArray("curve")) {
                assertTrue(key.getAsJsonObject().get("v").getAsFloat() <= 0.36f, graph);
            }
        }
    }

    @Test
    void burstGraphsStayWithinTheirParticleBudgets() throws Exception {
        var budgets = Map.of("burst", 42, "field", 54, "ring", 36, "stream", 45, "vortex", 58);
        for (var entry : budgets.entrySet()) {
            var graph = load("aeromanip_mist_" + entry.getKey());
            int particles = spawnBlocks(graph).stream()
                    .filter(block -> "vfx.block.spawn_burst".equals(block.get("type").getAsString()))
                    .mapToInt(block -> properties(block).get("count").getAsInt()).sum();
            assertTrue(particles > 0 && particles <= entry.getValue(), entry.getKey());
        }
    }

    private static JsonObject load(String name) throws Exception {
        try (var stream = AeromanipVfxGraphTest.class.getResourceAsStream(
                "/assets/academy/vfxgraph/" + name + ".json")) {
            assertNotNull(stream, "missing vfx graph: " + name);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
    }

    private static List<JsonObject> spawnBlocks(JsonObject root) {
        var result = new ArrayList<JsonObject>();
        for (var context : root.getAsJsonArray("contexts")) {
            var ctx = context.getAsJsonObject();
            if (!"SPAWN".equals(ctx.get("type").getAsString())) continue;
            for (var block : ctx.getAsJsonArray("blocks")) {
                result.add(block.getAsJsonObject());
            }
        }
        return result;
    }

    private static boolean hasTranslucentOutput(JsonObject root, String layer) {
        for (var context : root.getAsJsonArray("contexts")) {
            var ctx = context.getAsJsonObject();
            if (!"OUTPUT".equals(ctx.get("type").getAsString())) continue;
            for (var block : ctx.getAsJsonArray("blocks")) {
                var props = properties(block.getAsJsonObject());
                if (layer.equals(props.get("layer").getAsString())
                        && "translucent".equals(props.get("blend").getAsString())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasCurveParameter(JsonObject root, String id) {
        JsonArray parameters = root.getAsJsonArray("parameters");
        for (var parameter : parameters) {
            var p = parameter.getAsJsonObject();
            if (id.equals(p.get("id").getAsString()) && "CURVE".equals(p.get("type").getAsString())) {
                return true;
            }
        }
        return false;
    }

    private static JsonObject properties(JsonObject block) {
        return block.getAsJsonObject("properties");
    }
}
