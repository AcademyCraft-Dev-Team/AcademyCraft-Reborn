package org.academy.api.client.render.vfxgraph.runtime;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.VfxSeriesTestRegistration;
import org.academy.api.client.render.graph.model.Graph;
import org.academy.api.client.render.graph.model.GraphNode;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.graph.serialize.GraphSchemaVersion;
import org.academy.api.client.render.graph.serialize.JsonGraphCodec;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.model.*;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistrationEvent;
import org.academy.api.client.render.vfxgraph.serialize.JsonVfxGraphCodec;
import org.joml.Vector3f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;

class VfxGraphManagerTest {
    private static final ResourceLocation ASSET = ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/test_burst");
    private JsonGraphCodec codec;

    @Test
    void renewedNovaCastsReuseGraphsAndBuffersAndExpireAfterAStall() {
        var manager = VfxGraphManager.INSTANCE;
        var id = ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/lightning_nova");
        var casts = new ActiveEffect[20];
        for (var pulse = 0; pulse < 50; pulse++) {
            for (var cast = 0; cast < casts.length; cast++) {
                var effect = manager.spawnOrRefresh(id, new Vector3f(cast, 0, 0), "caster:" + cast);
                if (pulse == 0) casts[cast] = effect;
                assertSame(casts[cast], effect);
                effect.bindGameTime("time");
                effect.setGameTimeLifetimeSeconds(0.6f);
            }
            manager.tick(0.49f);
            assertEquals(20, manager.effectCount());
            for (var effect : casts) {
                var arcs = effect.effect().arcBuffer();
                assertNotNull(arcs);
                assertEquals(8, arcs.count());
            }
        }
        manager.tick(2);
        assertEquals(0, manager.effectCount(), "A slow frame must not retain expired pulse graphs");
    }

    @Test
    void refreshingStoppedEffectReplacesItWithoutLeavingDuplicateInstances() {
        registerAsset(burstGraph());
        var manager = VfxGraphManager.INSTANCE;
        var old = manager.spawnOrRefresh(ASSET, new Vector3f(), "caster:1");
        old.stop();
        var next = manager.spawnOrRefresh(ASSET, new Vector3f(), "caster:1");
        assertNotSame(old, next);
        assertEquals(1, manager.effectCount());
    }

    @BeforeEach
    void setUp() {
        VfxSeriesTestRegistration.install();
        codec = new JsonGraphCodec(new SimpleNodeRegistry());
        var manager = VfxGraphManager.INSTANCE;
        manager.init();
        manager.clearEffects();
        manager.invalidateAll();
    }

    @AfterEach
    void tearDown() {
        VfxGraphManager.INSTANCE.budget().setMaxParticlesPerEffect(10_000);
        VfxGraphManager.INSTANCE.close();
    }

    @Test
    void initialResourceReloadWaitsForClientBlockRegistration() throws IOException {
        var manager = new VfxGraphManager();
        var stream = getClass().getResourceAsStream("/assets/academy/vfxgraph/plasma_cannon_charge.json");
        assertNotNull(stream);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            manager.registerAsset(ASSET, JsonParser.parseReader(reader).getAsJsonObject());
        }

        var registrations = new AtomicInteger();
        Consumer<VfxBlockRegistrationEvent> listener = event -> registrations.incrementAndGet();
        NeoForge.EVENT_BUS.addListener(VfxBlockRegistrationEvent.class, listener);
        try {
            manager.init();
            manager.init();
            assertEquals(1, registrations.get());
            var effect = manager.spawn(ASSET, new Vector3f());
            manager.tick(1f / 60);
            assertTrue(effect.effect().buffer().count() > 0);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            manager.close();
        }
    }

    @Test
    void preparedResourcePackPublishesOnlyAfterBlockRegistration() throws IOException {
        var manager = new VfxGraphManager();
        var stream = getClass().getResourceAsStream("/assets/academy/vfxgraph/plasma_cannon_charge.json");
        assertNotNull(stream);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            var prepared = manager.decode(JsonParser.parseReader(reader).getAsJsonObject());
            manager.replacePack(Set.of(ASSET), Map.of(ASSET, prepared));
            manager.init();
            var effect = manager.spawn(ASSET, new Vector3f());
            manager.tick(1f / 60);
            assertTrue(effect.effect().buffer().count() > 0);
        } finally {
            manager.close();
        }
    }

    @Test
    void firstSpawnLazilyLoadsPackagedDischargeContainer() {
        var manager = VfxGraphManager.INSTANCE;
        var id = ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/sky_strike_thunderclap");
        var effect = manager.spawn(id, new Vector3f());
        effect.bind("time", () -> Value.of(0.3f));
        manager.tick(1f / 60);
        assertEquals(1, manager.effectCount());
        assertTrue(effect.effect().buffer().count() > 0);
    }

    private Graph burstGraph() {
        return new Graph("test_burst",
                List.of(
                        new GraphNode("spawn", "vfx.spawn_rate",
                                Map.of("rate", "10", "lifetime", "100", "shape", "point"), List.of(), 0f, 0f),
                        new GraphNode("out", "vfx.output_quad", Map.of(), List.of(), 0f, 0f)
                ),
                List.of(), List.of(), List.of("out"));
    }

    private void registerAsset(Graph graph) {
        VfxGraphManager.INSTANCE.registerAsset(ASSET, codec.encode(graph));
    }

    @Test
    void spawnTicksAndProducesParticles() {
        registerAsset(burstGraph());
        var effect = VfxGraphManager.INSTANCE.spawn(ASSET, new Vector3f(1f, 2f, 3f));
        assertNotNull(effect);
        assertEquals(1, VfxGraphManager.INSTANCE.effectCount());
        assertEquals(1f, effect.position().x, 1e-5f);

        for (var i = 0; i < 5; i++) {
            VfxGraphManager.INSTANCE.tick(0.1f);
        }
        assertEquals(5, effect.effect().buffer().count());
    }

    @Test
    void spawnUnknownAssetThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> VfxGraphManager.INSTANCE.spawn(ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/nope"),
                        new Vector3f()));
    }

    @Test
    void stopRemovesEffectOnNextTick() {
        registerAsset(burstGraph());
        var effect = VfxGraphManager.INSTANCE.spawn(ASSET, new Vector3f());
        VfxGraphManager.INSTANCE.stop(effect);
        VfxGraphManager.INSTANCE.tick(0.1f);
        assertEquals(0, VfxGraphManager.INSTANCE.effectCount());
    }

    @Test
    void clearEffectsRemovesAll() {
        registerAsset(burstGraph());
        VfxGraphManager.INSTANCE.spawn(ASSET, new Vector3f());
        VfxGraphManager.INSTANCE.spawn(ASSET, new Vector3f(5f, 0f, 0f));
        assertEquals(2, VfxGraphManager.INSTANCE.effectCount());
        VfxGraphManager.INSTANCE.clearEffects();
        assertEquals(0, VfxGraphManager.INSTANCE.effectCount());
    }

    @Test
    void reloadReplacesLiveEffectGraph() {
        registerAsset(burstGraph());
        var effect = VfxGraphManager.INSTANCE.spawn(ASSET, new Vector3f());
        for (var i = 0; i < 2; i++) {
            VfxGraphManager.INSTANCE.tick(0.1f);
        }
        assertEquals(2, effect.effect().buffer().count());

        // 重载：rate=0 → 重建模拟器，之后不再产粒
        var reloaded = new Graph("test_burst",
                List.of(
                        new GraphNode("spawn", "vfx.spawn_rate",
                                Map.of("rate", "0", "lifetime", "100", "shape", "point"), List.of(), 0f, 0f),
                        new GraphNode("out", "vfx.output_quad", Map.of(), List.of(), 0f, 0f)
                ),
                List.of(), List.of(), List.of("out"));
        registerAsset(reloaded);
        for (var i = 0; i < 2; i++) {
            VfxGraphManager.INSTANCE.tick(0.1f);
        }
        assertEquals(0, effect.effect().buffer().count());
    }

    @Test
    void particleCapLimitsNewSpawns() {
        var capGraph = new Graph("capped",
                List.of(
                        new GraphNode("spawn", "vfx.spawn_rate",
                                Map.of("rate", "10", "lifetime", "1000", "shape", "point"), List.of(), 0f, 0f),
                        new GraphNode("out", "vfx.output_quad", Map.of(), List.of(), 0f, 0f)
                ),
                List.of(), List.of(), List.of("out"));
        var assetId = ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/capped");
        VfxGraphManager.INSTANCE.registerAsset(assetId, codec.encode(capGraph));
        VfxGraphManager.INSTANCE.budget().setMaxParticlesPerEffect(5);

        var effect = VfxGraphManager.INSTANCE.spawn(assetId, new Vector3f());
        for (var i = 0; i < 50; i++) {
            VfxGraphManager.INSTANCE.tick(0.1f);
        }
        // 达到上限 5 后不再增长
        assertTrue(effect.effect().buffer().count() <= 5);
    }

    @Test
    void registerAssetWithVersionedJson() {
        var json = codec.encode(burstGraph());
        var wrapper = new JsonObject();
        wrapper.addProperty(GraphSchemaVersion.VERSION_FIELD, GraphSchemaVersion.CURRENT);
        json.entrySet().forEach(e -> wrapper.add(e.getKey(), e.getValue()));
        VfxGraphManager.INSTANCE.registerAsset(ASSET, wrapper);
        var graph = VfxGraphManager.INSTANCE.flatAsset(ASSET).orElseThrow();
        assertNotNull(graph);
        assertEquals(2, graph.nodes().size());
    }

    /**
     * M27 容器资产路径：kind:"vfx" 经 VfxGraphManager spawn 走容器执行器。
     */
    @Test
    void spawnContainerAssetThroughManager() {
        var system = new VfxSystem("test_container",
                List.of(
                        new VfxContext("ctx_spawn", VfxContextType.SPAWN, "",
                                List.of(new VfxBlock("bS", "vfx.block.spawn_rate",
                                        Map.of("rate", "10", "lifetime", "100", "shape", "point"), List.of())), 0f, 0f),
                        new VfxContext("ctx_out", VfxContextType.OUTPUT, "",
                                List.of(new VfxBlock("bO", "vfx.block.output_quad", Map.of(), List.of())), 0f, 0f)
                ),
                List.of(),
                List.of(new VfxFlowEdge("ctx_spawn", "ctx_out")),
                List.of(),
                List.of(),
                List.of("bO"));

        var containerAsset = ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/test_container");
        var json = new JsonVfxGraphCodec(new SimpleNodeRegistry()).encode(system);
        VfxGraphManager.INSTANCE.registerAsset(containerAsset, json);

        var effect = VfxGraphManager.INSTANCE.spawn(containerAsset, new Vector3f(1f, 2f, 3f));
        assertNotNull(effect);
        for (var i = 0; i < 5; i++) {
            VfxGraphManager.INSTANCE.tick(0.1f);
        }
        assertEquals(5, effect.effect().buffer().count());
    }
}
