package org.academy.api.server.ability;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContactShockGraphTest {
    @Test
    void contactShockIsABriefJaggedDischarge() throws Exception {
        var root = load("contact_shock");
        assertEquals("contact_shock", root.get("id").getAsString(),
                "graph id must match its asset name so the client can resolve it");

        var spawn = contextsOfType(root, "SPAWN");
        var output = contextsOfType(root, "OUTPUT");
        assertEquals(1, spawn.size());
        assertEquals(1, output.size());

        var bolt = firstBlockOfType(spawn.getFirst(), "vfx.block.electric_bolt");
        assertNotNull(bolt, "contact shock is an analytic bolt, not a smoke puff");
        var boltProps = bolt.getAsJsonObject("properties");
        assertTrue(boltProps.get("duration").getAsFloat() <= 0.25f);
        assertTrue(boltProps.get("width").getAsFloat() <= 0.02f);
        var strands = boltProps.get("strands").getAsFloat();
        assertTrue(strands >= 2f && strands <= 4f, "2-4 strands keeps the close-range arc readable");
        assertTrue(boltProps.get("flicker_rate").getAsFloat() >= 15f);

        var arc = firstBlockOfType(output.getFirst(), "vfx.block.output_arc");
        assertNotNull(arc);
        var arcProps = arc.getAsJsonObject("properties");
        assertEquals("glow", arcProps.get("blend").getAsString());
        assertTrue(arcProps.get("branch_depth").getAsInt() >= 1, "contact arcs need visible forks");
        assertTrue(arcProps.get("noise_strength").getAsFloat() > 0f,
                "noise gives the arc its electric wobble");
        assertTrue(arcProps.get("sparks").getAsInt() > 0, "endpoint sparks sell the contact hit");
        assertTrue(arcProps.get("segments").getAsInt() >= 8);
    }

    @Test
    void sharedArcOutputKeepsBranchesNoiseAndSparks() throws Exception {
        var root = load("arc_generate");
        var arc = firstBlockOfType(contextsOfType(root, "OUTPUT").getFirst(), "vfx.block.output_arc");
        assertNotNull(arc);
        var props = arc.getAsJsonObject("properties");
        assertTrue(props.get("branch_depth").getAsInt() >= 1,
                "branch_depth=0 was the direct cause of the smooth ribbon look");
        assertTrue(props.get("branch_count").getAsInt() >= 1);
        assertTrue(props.get("noise_strength").getAsFloat() > 0f);
        assertTrue(props.get("sparks").getAsInt() > 0);
        assertTrue(props.get("branch_brightness_scale").getAsFloat() < 1f,
                "forks must stay dimmer than the main channel");
    }

    private static JsonObject load(String name) throws Exception {
        try (var stream = ContactShockGraphTest.class.getResourceAsStream(
                "/assets/academy/vfxgraph/" + name + ".json")) {
            assertNotNull(stream, "missing vfx graph: " + name);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
    }

    private static List<JsonObject> contextsOfType(JsonObject root, String type) {
        var result = new ArrayList<JsonObject>();
        JsonArray contexts = root.getAsJsonArray("contexts");
        for (var element : contexts) {
            var context = element.getAsJsonObject();
            if (type.equals(context.get("type").getAsString())) result.add(context);
        }
        return result;
    }

    private static JsonObject firstBlockOfType(JsonObject context, String type) {
        for (var element : context.getAsJsonArray("blocks")) {
            var block = element.getAsJsonObject();
            if (type.equals(block.get("type").getAsString())) return block;
        }
        return null;
    }
}
