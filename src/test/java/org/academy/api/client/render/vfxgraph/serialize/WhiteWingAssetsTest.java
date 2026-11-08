package org.academy.api.client.render.vfxgraph.serialize;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.GraphEffect;
import org.academy.api.client.render.vfxgraph.model.VfxContextType;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlocks;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.client.render.vfxgraph.render.CurveStripMesh;
import org.academy.api.client.render.vfxgraph.render.RenderSpec;
import org.academy.api.common.arc.ArcPath;
import org.academy.api.common.arc.path.CirclePath;
import org.academy.api.common.arc.path.LinePath;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WhiteWingAssetsTest {
    private static final String[] ASSETS = {"white_wings", "white_wing_slash", "white_wing_dash",
            "white_wing_guard", "white_wing_transition"};

    @Test void packagedGraphsDecodeAndKeepBoundFramesInTheirOwnTranslucentAndGlowOutputs() throws Exception {
        for (var name : ASSETS) {
            var metadata = new SimpleNodeRegistry();
            var blocks = new VfxBlockRegistry();
            VfxBlocks.registerAll(metadata, blocks);
            try (var stream = getClass().getResourceAsStream("/assets/academy/vfxgraph/" + name + ".json")) {
                assertNotNull(stream, name);
                var codec = new JsonVfxGraphCodec(metadata);
                var system = codec.decode(JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject());
                assertEquals(system, codec.decode(codec.encode(system)), name);
                var color = system.parameters().stream().filter(parameter -> parameter.id().equals("color"))
                        .findFirst().orElseThrow().defaultValue().asColor();
                assertEquals(1, color.x()); assertEquals(1, color.y()); assertEquals(1, color.z()); assertEquals(1, color.w());
                for (var context : system.contexts()) for (var block : context.blocks()) {
                    assertNotNull(metadata.find(block.type()), name + " " + block.type());
                    if (block.type().equals("vfx.block.bound_path_strip")) assertEquals(VfxContextType.SPAWN, context.type());
                    if (block.type().equals("vfx.block.output_curve_strip")) {
                        assertEquals(VfxContextType.OUTPUT, context.type());
                        assertTrue(system.outputs().contains(block.id()));
                    }
                }
                var effect = GraphEffect.container(system, blocks, new VfxOperatorRegistry(), system.parameters());
                effect.setLiveParam("lod_points", Value.of(6));
                effect.setArcSource("paths", time -> List.of(new ArcPath(new LinePath(new Vector3f(), new Vector3f(32, 0, 0)),
                        List.of(), 4, List.of())));
                effect.setArcSource("halo", time -> List.of(new ArcPath(new CirclePath(new Vector3f(), new Vector3f(0, 1, 0), .43f),
                        List.of(), 8, List.of())));
                effect.setArcSource("impact", time -> List.of(new ArcPath(new LinePath(new Vector3f(), new Vector3f(0, 2, 0)),
                        List.of(), 8, List.of())));
                effect.tick(.016f);
                var buffer = effect.stripBuffer();
                assertNotNull(buffer);
                assertTrue(buffer.count() > 0, name);
                assertEquals(0, effect.buffer().count(), "Energy paths must stay out of the particle trail pool");
                assertTrue(effect.specs().stream().anyMatch(spec -> spec.blend() == RenderSpec.Blend.TRANSLUCENT));
                assertTrue(effect.specs().stream().anyMatch(RenderSpec::feedsBloom));
                for (var spec : effect.specs()) {
                    assertEquals(RenderSpec.Geometry.CURVE_STRIP, spec.geometry(), name);
                    assertEquals(name.equals("white_wing_slash") ? 2 : 1, spec.curveStrip().crossSections(), name);
                    assertTrue(spec.softDepth(), "Feathers must keep ordinary world depth");
                    assertTrue(CurveStripMesh.vertexCount(buffer, spec) > 0, name + " " + spec.layer());
                    assertShader(spec.vertexShader().toString(), ".vsh");
                    assertShader(spec.fragmentShader().toString(), ".fsh");
                }
                for (int i = 0; i < buffer.count(); i++) {
                    var strip = buffer.strip(i);
                    assertTrue(strip.size() <= 6, name + " must bind its final sampling budget to lod_points");
                    assertEquals(1, strip.red()); assertEquals(1, strip.green()); assertEquals(1, strip.blue());
                    assertTrue(effect.specs().stream().anyMatch(spec -> spec.matchesArcLayer(strip.layer())));
                }
                if (name.equals("white_wing_guard")) assertTrue(buffer.strip(0).closed(), "Guard halo seam must close");
                effect.setLiveParam("opacity", Value.of(0f));
                effect.setLiveParam("guard_strength", Value.of(0f));
                effect.setLiveParam("impact_strength", Value.of(0f));
                effect.tick(.016f);
                assertEquals(0, buffer.count(), "Cleared live opacity must release the previous frame's geometry");
            }
        }
    }

    private void assertShader(String id, String extension) {
        var split = id.indexOf(':');
        var path = "/assets/" + id.substring(0, split) + "/shaders/" + id.substring(split + 1) + extension;
        assertNotNull(getClass().getResource(path), path);
    }
}
