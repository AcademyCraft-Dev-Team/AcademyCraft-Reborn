package org.academy.api.client.render.vfxgraph.runtime;

import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.academy.VfxSeriesTestRegistration;
import org.joml.Vector3f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证随 mod 打包的示例图资产可用（asset 注册路径，M15-02）。
 */
class SampleAssetsTest {
    @BeforeEach
    void setUp() {
        VfxSeriesTestRegistration.install();
        var manager = VfxGraphManager.INSTANCE;
        manager.init();
        manager.clearEffects();
        manager.invalidateAll();
    }

    @AfterEach
    void tearDown() {
        VfxGraphManager.INSTANCE.close();
    }

    @Test
    void ribbonOutputRecordsEachUpdatedPosition() {
        var id = ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/demo_ribbon");
        var effect = VfxGraphManager.INSTANCE.spawn(id, new Vector3f());
        var particles = effect.effect().buffer();
        effect.tick(1f / 60);
        var first = particles.positionZ(0);
        effect.tick(1f / 60);
        assertEquals(2, particles.trailSize(0));
        assertEquals(particles.positionZ(0), particles.trailZ(0, 0));
        assertEquals(first, particles.trailZ(0, 1));
        assertNotEquals(first, particles.positionZ(0));
    }

    @Test
    void packagedAssetsDecodeAndSpawn() {
        for (var name : new String[]{"demo_burst", "demo_fountain", "demo_ribbon", "minimal_burst", "demo_fire",
                "surface_arc", "contact_arc", "spark", "demo_blender_arc", "arc_generate", "plasma_cannon_charge",
                "plasma_cannon_focus", "plasma_cannon_projectile", "plasma_cannon_impact", "entity_smoke",
                "platinum_execution", "aeromanip_mist_burst", "aeromanip_mist_field",
                "aeromanip_mist_ring", "aeromanip_mist_stream", "aeromanip_mist_blade",
                "aeromanip_mist_vortex", "bioelectric_surface", "bioelectric_hand"}) {
            var stream = getClass().getResourceAsStream("/assets/academy/vfxgraph/" + name + ".json");
            assertNotNull(stream, "sample asset " + name + " should be packaged");
            var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var assetId = ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/" + name);
            VfxGraphManager.INSTANCE.registerAsset(assetId, json);

            var effect = VfxGraphManager.INSTANCE.spawn(assetId, new Vector3f(0f, 0f, 0f));
            assertNotNull(effect);
            assertNotNull(effect.spec());
            if (name.equals("entity_smoke")) {
                var texture = effect.spec().texture();
                assertNotNull(texture);
                assertEquals("academy:textures/ability/generic/effect/smokes.png",
                        texture.toString());
            }
            // 步进若干帧：确保曲线/渐变参数、多层 spawn、over-life 节点全链路可模拟
            for (var i = 0; i < 30; i++) {
                effect.tick(1f / 60f);
            }
        }
        assertEquals(24, VfxGraphManager.INSTANCE.effectCount());
    }
}
