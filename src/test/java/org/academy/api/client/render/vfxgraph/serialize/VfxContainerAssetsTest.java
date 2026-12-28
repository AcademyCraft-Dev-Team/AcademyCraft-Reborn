package org.academy.api.client.render.vfxgraph.serialize;

import com.google.gson.JsonParser;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlocks;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.client.render.vfxgraph.operator.VfxOperators;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.academy.api.client.render.vfxgraph.validate.VfxGraphValidator;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 打包的主 VFX 资产均为容器 schema（kind:"vfx"），解码 + 校验通过。
 */
class VfxContainerAssetsTest {
    @Test
    void kineticSmokeAndSparksUseDistinctRuntimeLayers() throws Exception {
        try (var input = getClass().getResourceAsStream("/assets/academy/vfxgraph/kinetic_throw_impact.json")) {
            assertNotNull(input);
            var layers = new HashMap<String, Byte>();
            var graph = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var context : graph.getAsJsonArray("contexts")) {
                for (var entry : context.getAsJsonObject().getAsJsonArray("blocks")) {
                    var block = entry.getAsJsonObject();
                    var properties = block.getAsJsonObject("properties");
                    if (properties.has("layer")) layers.put(block.get("id").getAsString(),
                            ParticleBuffer.layerByte(properties.get("layer").getAsString()));
                }
            }
            assertNotNull(layers.get("billow"));
            assertNotNull(layers.get("ejecta"));
            assertEquals(layers.get("billow"), layers.get("draw"));
            assertEquals(layers.get("ejecta"), layers.get("draw_ejecta"));
            assertNotEquals(layers.get("draw"), layers.get("draw_ejecta"));
        }
    }

    @Test
    void packagedAssetsAreContainerSchemaAndValidate() {
        var metadata = new SimpleNodeRegistry();
        var blocks = new VfxBlockRegistry();
        var ops = new VfxOperatorRegistry();
        VfxBlocks.registerAll(metadata, blocks);
        VfxOperators.registerAll(metadata, ops);
        var codec = new JsonVfxGraphCodec(metadata);
        var validator = new VfxGraphValidator(metadata);

        for (String name : new String[]{"demo_burst", "demo_fountain", "demo_ribbon", "minimal_burst", "demo_fire",
                "plasma_cannon_charge", "plasma_cannon_focus", "plasma_cannon_projectile", "plasma_cannon_impact", "entity_smoke",
                "platinum_execution", "aeromanip_mist_burst", "aeromanip_mist_field",
                "aeromanip_mist_ring", "aeromanip_mist_stream", "aeromanip_mist_blade", "aeromanip_mist_vortex",
                "arc_generate", "kinetic_throw_impact"}) {
            var stream = getClass().getResourceAsStream("/assets/academy/vfxgraph/" + name + ".json");
            assertNotNull(stream, "asset should exist: " + name);
            var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("vfx", json.get("kind").getAsString(), "asset must be container schema: " + name);

            var system = codec.decode(json);
            var issues = validator.validate(system);
            assertTrue(issues.isEmpty(), "asset should validate: " + name + " -> " + issues);
            assertTrue(system.contexts().size() >= 2, "asset should have contexts: " + name);
        }
    }
}
