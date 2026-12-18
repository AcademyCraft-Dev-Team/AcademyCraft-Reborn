package org.academy.api.client.render.vfxgraph.serialize;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class AeromanipBladeAssetTest {
    private static final String GRAPH_PATH = "/assets/academy/vfxgraph/aeromanip_mist_blade.json";

    @Test
    void bladeUsesThinPlanarSlashWithDedicatedSheetShaders() {
        var graphStream = getClass().getResourceAsStream(GRAPH_PATH);
        assertNotNull(graphStream);
        var graph = JsonParser.parseReader(
                new InputStreamReader(graphStream, StandardCharsets.UTF_8)).getAsJsonObject();

        var spawn = context(graph, "SPAWN").getAsJsonArray("blocks");
        assertEquals(1, spawn.size());
        var sheet = spawn.get(0).getAsJsonObject();
        assertEquals("vfx.block.planar_sheet", sheet.get("type").getAsString());
        var settings = sheet.getAsJsonObject("properties");
        assertEquals("slash", settings.get("profile").getAsString());
        assertTrue(settings.get("thickness").getAsDouble() <= .12);
        assertTrue(settings.get("edge_opacity").getAsDouble() > 0);
        var output = context(graph, "OUTPUT").getAsJsonArray("blocks");
        assertEquals(1, output.size());
        for (var element : output) {
            var properties = element.getAsJsonObject().getAsJsonObject("properties");
            assertEquals("blade", properties.get("layer").getAsString());
            assertEquals("academy:core/vfxgraph_planar_sheet", properties.get("vertex").getAsString());
            assertEquals("academy:core/vfxgraph_aeromanip_sheet", properties.get("shader").getAsString());
            assertShaderExists(properties.get("vertex").getAsString(), ".vsh");
            assertShaderExists(properties.get("shader").getAsString(), ".fsh");
        }
    }

    private static JsonObject context(JsonObject graph, String type) {
        var contexts = graph.getAsJsonArray("contexts");
        for (var element : contexts) {
            var context = element.getAsJsonObject();
            if (type.equals(context.get("type").getAsString())) return context;
        }
        throw new AssertionError("missing context " + type);
    }

    private void assertShaderExists(String id, String extension) {
        var separator = id.indexOf(':');
        var namespace = id.substring(0, separator);
        var path = id.substring(separator + 1);
        assertNotNull(getClass().getResourceAsStream(
                        "/assets/" + namespace + "/shaders/" + path + extension),
                "missing shader resource " + id + extension);
    }
}
