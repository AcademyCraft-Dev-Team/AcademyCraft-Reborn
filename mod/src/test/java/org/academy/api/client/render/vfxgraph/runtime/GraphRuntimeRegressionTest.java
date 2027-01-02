package org.academy.api.client.render.vfxgraph.runtime;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.academy.VfxSeriesTestRegistration;
import org.academy.api.client.render.graph.model.Graph;
import org.academy.api.client.render.graph.model.GraphNode;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.graph.serialize.JsonGraphCodec;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.block.BlockGeometryFrame;
import org.academy.api.client.render.vfxgraph.block.EffectBlockGeometrySource;
import org.academy.api.client.render.vfxgraph.instance.InstanceGeometryFrame;
import org.academy.api.client.render.vfxgraph.render.RenderSpec;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.academy.internal.client.render.effect.FrameContext;
import org.academy.internal.client.render.effect.TickingVfx;
import org.academy.internal.client.render.effect.VfxContexts;
import org.joml.Vector3f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class GraphRuntimeRegressionTest {
    private static final ResourceLocation TEST = id("runtime_test");
    private VfxGraphManager manager;

    private static ResourceLocation id(String name) {
        return ResourceLocation.parse("academy:vfxgraph/" + name);
    }

    private static JsonObject asset(String name) throws IOException {
        try (var stream = GraphRuntimeRegressionTest.class.getResourceAsStream("/assets/academy/vfxgraph/" + name + ".json")) {
            return JsonParser.parseString(new String(Objects.requireNonNull(stream).readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @BeforeEach
    void setUp() {
        VfxSeriesTestRegistration.install();
        manager = VfxGraphManager.INSTANCE;
        manager.init();
        manager.clearEffects();
        manager.invalidateAll();
    }

    @AfterEach
    void tearDown() {
        manager.budget().setMaxParticlesPerEffect(10_000);
        manager.close();
    }

    @Test
    void plasmaSamplesOnlyItsTwoMovingLayersOncePerStep() {
        var effect = manager.spawn(id("plasma_cannon_projectile"), new Vector3f());
        effect.bindGameTime("time");
        effect.bind("projectile_position", () -> Value.of(new Vector3f(0, 0, 20 * effect.gameAgeSeconds())));
        effect.bind("projectile_direction", () -> Value.of(new Vector3f(0, 0, 1)));
        effect.bind("launch_scale", () -> Value.of(1f));
        var buffer = effect.effect().buffer();
        for (int step = 1; step <= 12; step++) {
            manager.tick(1f / 60);
            manager.tick(0);
            int white = 0, plasma = 0;
            for (int i = 0; i < buffer.count(); i++) {
                if (buffer.layer(i) == ParticleBuffer.layerByte("trail_white")) white++;
                else if (buffer.layer(i) == ParticleBuffer.layerByte("trail_plasma")) plasma++;
                else {
                    assertEquals(0, buffer.trailSize(i));
                    continue;
                }
                assertEquals(Math.min(step, ParticleBuffer.TRAIL_LENGTH), buffer.trailSize(i));
                assertEquals(buffer.positionZ(i), buffer.trailZ(i, 0));
                if (step > 1) assertTrue(buffer.trailZ(i, 0) > buffer.trailZ(i, 1));
            }
            assertEquals(2, white);
            assertEquals(3, plasma);
        }
    }

    @Test
    void overlappingOutputsShareOneSampleAndReplayOwnsItsHistory() throws IOException {
        var json = asset("demo_ribbon");
        var contexts = json.getAsJsonArray("contexts");
        var outputs = contexts.get(contexts.size() - 1).getAsJsonObject().getAsJsonArray("blocks");
        var line = outputs.get(0).getAsJsonObject().deepCopy();
        line.addProperty("type", "vfx.block.output_line");
        line.addProperty("id", "another");
        outputs.add(line);
        json.getAsJsonArray("outputs").add("another");
        manager.registerAsset(TEST, json);
        var effect = manager.spawn(TEST, new Vector3f());
        manager.tick(1f / 60);
        var buffer = effect.effect().buffer();
        assertEquals(1, buffer.count());
        assertEquals(1, buffer.trailSize(0));
        manager.tick(1f / 60);
        var history = TemporalGraphFrame.capture(effect, manager.budget());
        buffer.kill(0);
        var reused = buffer.spawn();
        buffer.setLifetime(reused, 10);
        manager.tick(1f / 60);
        assertEquals(2, buffer.trailSize(0));
        assertEquals(1, buffer.trailSize(reused));
        assertEquals(2, history.particles().trailSize(0));
    }

    @Test
    void burstAdmissionNeverPreventsAging() {
        for (int cap : new int[]{5, 80, 10_000}) {
            manager.budget().setMaxParticlesPerEffect(cap);
            var effect = manager.spawn(id("minimal_burst"), new Vector3f());
            manager.tick(0.05f);
            var buffer = effect.effect().buffer();
            assertEquals(Math.min(80, cap), buffer.count());
            assertEquals(0.3f, buffer.startSize(buffer.count() - 1));
            manager.budget().setMaxParticlesPerEffect(3);
            manager.tick(0.05f);
            assertEquals(0.1f, buffer.age(0), 0.0001f);
            for (int i = 2; i < 80; i++) manager.tick(0.05f);
            assertEquals(0, buffer.count());
            manager.clearEffects();
        }
    }

    @Test
    void clearInvalidatesExistingHandles() {
        var effect = manager.spawn(id("minimal_burst"), new Vector3f());
        manager.clearEffects();
        assertTrue(effect.isStopped());
        assertTrue(effect.isExpired());
    }

    @Test
    void spawnedDuringTickStartsNextFrameAndFailureIsIsolated() {
        var asset = id("minimal_burst");
        var bad = manager.spawn(asset, new Vector3f());
        var sibling = manager.spawn(asset, new Vector3f());
        bad.bind("time", () -> {
            manager.spawn(asset, new Vector3f());
            throw new IllegalStateException("injected");
        });
        manager.tick(0.05f);
        assertTrue(bad.isStopped());
        assertEquals(0.05f, sibling.gameAgeSeconds());
        assertEquals(2, manager.effectCount());
        assertEquals(0, manager.activeEffects().getLast().gameAgeSeconds());
        manager.tick(0.05f);
        assertEquals(0.05f, manager.activeEffects().getLast().gameAgeSeconds());
    }

    @Test
    void bothMeshFormatsSelectTheCube() {
        for (var type : new String[]{"vfx.output_mesh", "vfx.block.output_mesh"}) {
            var node = new GraphNode("mesh", type,
                    Map.of(), List.of(), 0, 0);
            assertEquals(RenderSpec.Geometry.MESH, RenderSpec.fromOutputNode(node).geometry());
        }
    }

    @Test
    void capIsSharedAcrossEmittersAndReleasedOnDeath() throws IOException {
        var json = asset("minimal_burst");
        var blocks = json.getAsJsonArray("contexts").get(0).getAsJsonObject().getAsJsonArray("blocks");
        var spawn = blocks.get(0).getAsJsonObject();
        spawn.getAsJsonObject("properties").addProperty("count", "3");
        spawn.getAsJsonObject("properties").addProperty("lifetime", "0.1");
        var rate = spawn.deepCopy();
        rate.addProperty("id", "continuous");
        rate.addProperty("type", "vfx.block.spawn_rate");
        rate.getAsJsonObject("properties").addProperty("rate", "100");
        blocks.add(rate);
        manager.registerAsset(TEST, json);
        manager.budget().setMaxParticlesPerEffect(5);
        var effect = manager.spawn(TEST, new Vector3f());
        var buffer = effect.effect().buffer();
        manager.tick(0.05f);
        assertEquals(5, buffer.count());
        assertEquals(0.3f, buffer.startSize(4));
        manager.tick(0);
        assertEquals(0.05f, buffer.age(0));
        manager.tick(0.05f);
        assertEquals(0, buffer.count());
        manager.tick(0.05f);
        assertEquals(5, buffer.count());
        assertTrue(buffer.seed(0) > 5);
    }

    @Test
    void fixedSlotsAndProceduralEmittersRespectAdmissionAndKeepUpdating() {
        manager.budget().setMaxParticlesPerEffect(2);
        for (var name : List.of("sky_strike_thunderclap", "iron_sand_cloud", "plasma_cannon_projectile", "aeromanip_mist_blade")) {
            var active = manager.spawn(id(name), new Vector3f());
            active.bind("time", () -> Value.of(0.15f));
            for (int step = 0; step < 4; step++) {
                manager.tick(0.05f);
                assertFalse(active.isStopped(), name);
                assertTrue(active.effect().buffer().count() <= 2, name);
            }
            if (name.equals("iron_sand_cloud")) {
                var arcs = active.effect().arcBuffer();
                assertNotNull(arcs);
                assertTrue(arcs.count() > 0);
            }
            manager.clearEffects();
        }
    }

    @Test
    void duplicateOutputCannotReplaceLiveOrFutureEffects() throws IOException {
        var json = asset("demo_ribbon");
        manager.registerAsset(TEST, json);
        var active = manager.spawn(TEST, new Vector3f());
        var original = active.effect();
        var contexts = json.getAsJsonArray("contexts");
        var blocks = contexts.get(contexts.size() - 1).getAsJsonObject().getAsJsonArray("blocks");
        var line = blocks.get(0).getAsJsonObject().deepCopy();
        line.addProperty("type", "vfx.block.output_line");
        line.addProperty("id", "another");
        blocks.add(line);
        var outputs = json.getAsJsonArray("outputs");
        outputs.add(outputs.get(0));
        assertThrows(IllegalArgumentException.class, () -> manager.registerAsset(TEST, json));
        assertSame(original, active.effect());
        assertEquals(1, manager.spawn(TEST, new Vector3f()).specs().size());
        outputs.remove(1);
        outputs.add("another");
        manager.registerAsset(TEST, json);
        assertEquals(2, active.specs().size());
    }

    @Test
    void preparedPackIsInvisibleUntilPublicationAndReusesTheDecodedGraph() throws Exception {
        var flat = new Graph("flat", List.of(new GraphNode("out", "vfx.output_quad", Map.of(), List.of(), 0, 0)),
                List.of(), List.of(), List.of("out"));
        var json = new JsonGraphCodec(new SimpleNodeRegistry()).encode(flat);
        try (var worker = Executors.newSingleThreadExecutor()) {
            var definition = worker.submit(() -> manager.decode(json)).get();
            assertTrue(manager.flatAsset(TEST).isEmpty());
            assertEquals(0, manager.effectCount());
            manager.replacePack(Set.of(TEST), Map.of(TEST, definition));
            assertSame(definition.flat().orElseThrow(), manager.flatAsset(TEST).orElseThrow());
            var first = manager.spawn(TEST, new Vector3f());
            var second = manager.spawn(TEST, new Vector3f());
            assertNotSame(first.effect().buffer(), second.effect().buffer());
        }
    }

    @Test
    void invalidReloadPreservesLiveAndFutureEffectsAndValidFormatsSwitchTogether() throws IOException {
        var valid = asset("minimal_burst");
        manager.registerAsset(TEST, valid);
        var active = manager.spawn(TEST, new Vector3f());
        var original = active.effect();
        for (var target : List.of("ctx0", "missing")) {
            var bad = valid.deepCopy();
            var edge = new JsonObject();
            edge.addProperty("from", "ctx2");
            edge.addProperty("to", target);
            bad.getAsJsonArray("flow").add(edge);
            assertThrows(IllegalArgumentException.class, () -> manager.registerAsset(TEST, bad));
            assertSame(original, active.effect());
        }
        var unknown = valid.toString().replace("vfx.block.spawn_burst", "vfx.block.unknown");
        assertThrows(IllegalArgumentException.class, () -> manager.reloadFromContent(TEST, unknown));
        var another = manager.spawn(TEST, new Vector3f());
        manager.tick(0.05f);
        assertEquals(80, active.effect().buffer().count());
        assertEquals(80, another.effect().buffer().count());
        var flat = new Graph("flat", List.of(new GraphNode("out", "vfx.output_quad", Map.of(), List.of(), 0, 0)),
                List.of(), List.of(), List.of("out"));
        manager.registerAsset(id("runtime_test.json"), new JsonGraphCodec(new SimpleNodeRegistry()).encode(flat));
        var third = manager.spawn(TEST, new Vector3f());
        manager.tick(0.05f);
        for (var effect : manager.activeEffects()) assertEquals(0, effect.effect().buffer().count());
        manager.registerAsset(TEST, valid);
        third.effect().setParameter("spawn", "count", "4");
        manager.tick(0.05f);
        assertEquals(4, third.effect().buffer().count());
        assertEquals(80, active.effect().buffer().count());
        var old = active.effect();
        manager.replacePack(Set.of(TEST), Map.of());
        assertSame(old, active.effect());
        manager.replacePack(Set.of(), Map.of());
        assertTrue(active.isStopped());
        assertThrows(IllegalArgumentException.class, () -> manager.spawn(TEST, new Vector3f()));
    }

    @Test
    void blockExtractionAndSimulationShareOneSample() {
        var active = manager.spawn(id("dir_strike_ground"), new Vector3f());
        var samples = new AtomicInteger();
        active.bindBlockGeometry(time -> {
            samples.incrementAndGet();
            return null;
        });
        var graph = active.effect();
        graph.sampleBlockGeometry(1);
        graph.tick(0.05f, 1);
        graph.sampleBlockGeometry(1);
        graph.blockGeometryFrame();
        assertEquals(1, samples.get());
        graph.tick(0.05f, 2);
        assertEquals(2, samples.get());
    }

    @Test
    void onlyDedicatedBlockOutputsCanOwnTheReplayTimeline() {
        var ground = manager.spawn(id("dir_strike_ground"), new Vector3f());
        var particles = manager.spawn(id("minimal_burst"), new Vector3f());
        var samples = new AtomicInteger();
        var source = new EffectBlockGeometrySource() {
            @Override
            public boolean ownsTimeline() {
                return true;
            }

            @Override
            public BlockGeometryFrame sample(float timeSeconds) {
                samples.incrementAndGet();
                return new BlockGeometryFrame(new ByteBuffer[0], new int[0]);
            }
        };
        ground.bindBlockGeometry(time -> null);
        assertFalse(ground.hasIndependentBlockTimeline());
        ground.bindBlockGeometry(source);
        particles.bindBlockGeometry(source);
        assertTrue(ground.hasIndependentBlockTimeline());
        assertFalse(particles.hasIndependentBlockTimeline());
        ground.effect().sampleBlockGeometry(10);
        ground.effect().sampleBlockGeometry(10);
        ground.effect().sampleBlockGeometry(11);
        assertEquals(2, samples.get());
        assertEquals(0f, ground.gameAgeSeconds());
        ground.stop();
        assertFalse(ground.hasIndependentBlockTimeline());
    }

    @Test
    void electronBeamReplayOwnsVertexAndInstanceBytes() {
        var active = manager.spawn(id("electron_beam"), new Vector3f());
        var vertices = ByteBuffer.allocateDirect(128).putFloat(0, 4f);
        var matrices = ByteBuffer.allocateDirect(128).putFloat(48, 9f);
        long empty = TemporalGraphFrame.estimatedBytes(active.effect());
        active.bindInstanceGeometry(time -> new InstanceGeometryFrame(vertices, 4, matrices, 1));
        manager.tick(0.05f);
        var frame = TemporalGraphFrame.capture(active, manager.budget());
        assertEquals(empty + 144, TemporalGraphFrame.estimatedBytes(active.effect()));
        vertices.putFloat(0, 0f);
        matrices.putFloat(48, 0f);
        manager.clearEffects();
        var captured = frame.instances();
        assertNotNull(captured);
        var capturedVertices = captured.vertices();
        var capturedInstances = captured.instances();
        assertNotNull(capturedVertices);
        assertNotNull(capturedInstances);
        assertEquals(4f, capturedVertices.getFloat(0));
        assertEquals(9f, capturedInstances.getFloat(48));
        assertEquals(80, capturedVertices.remaining());
        assertTrue(capturedInstances.isReadOnly());
    }

    @Test
    void cleanupReleasesSiblingsExactlyOnceAndPreservesServicesUntilClose() {
        var removed = new ArrayList<String>();
        class Probe implements TickingVfx {
            final String name;

            Probe(String name) {
                this.name = name;
            }

            public void tick(FrameContext context) {
            }

            public boolean isAlive() {
                return true;
            }

            public void onRemoved() {
                removed.add(name);
                if (!name.equals("service")) throw new IllegalStateException(name);
            }
        }
        VfxContexts.registerService(new Probe("service"));
        VfxContexts.register(new Probe("first"));
        VfxContexts.register(new Probe("second"));
        var failure = assertThrows(IllegalStateException.class, VfxContexts::resetWorld);
        assertEquals("first", failure.getMessage());
        assertEquals("second", failure.getSuppressed()[0].getMessage());
        VfxContexts.resetWorld();
        assertEquals(List.of("first", "second"), removed);
        VfxContexts.close();
        VfxContexts.close();
        assertEquals(List.of("first", "second", "service"), removed);
    }

    @Test
    void stoppedDuringBindingDoesNotRunAgainOrSkipSiblings() {
        var first = manager.spawn(id("minimal_burst"), new Vector3f());
        var stopped = manager.spawn(id("minimal_burst"), new Vector3f());
        first.bind("stop", () -> {
            stopped.stop();
            return Value.of(0);
        });
        stopped.bind("fail", () -> fail("stopped binding ran"));
        manager.tick(0.05f);
        assertEquals(1, manager.effectCount());
        assertEquals(0, stopped.gameAgeSeconds());
    }

    @Test
    void longFramesAndHighRatesUseTheSameTimeForLifetimeAndSimulation() {
        assertEquals(0, VfxGraphManager.frameDelta(1, 500_000_001, true));
        assertEquals(0.1f, VfxGraphManager.frameDelta(1, 500_000_001, false));
        var active = manager.spawn(id("minimal_burst"), new Vector3f());
        for (float rate : new float[]{0, 0.5f, 16, 64}) {
            float elapsed = VfxGraphManager.scaledDelta(1f / 60, rate);
            assertEquals(rate / 60f, elapsed, 0.00001f);
            assertEquals(elapsed, active.simulationStep(elapsed, true));
        }
    }

    @Test
    void refreshIsAFullReplacementOfPacketParametersAndBounds() {
        var asset = id("minimal_burst");
        var first = manager.spawnOrRefresh(asset, new Vector3f(), "cast");
        first.bind("stale", () -> Value.of(4f));
        first.setCullingSphere(new Vector3f(9), 20);
        first.setAlwaysVisible(true);
        first.setMinimumFarPlane(512);
        manager.tick(0.05f);
        assertNotNull(first.effect().liveParam("stale"));
        var next = manager.spawnOrRefresh(asset, new Vector3f(3), "cast");
        manager.tick(0.05f);
        assertSame(first, next);
        assertNull(next.effect().liveParam("stale"));
        assertEquals(new Vector3f(3), next.cullingCenter());
        assertEquals(0, next.minimumFarPlane());
        assertFalse(next.alwaysVisible());
        assertEquals(0.05f, next.gameAgeSeconds());
    }
}
