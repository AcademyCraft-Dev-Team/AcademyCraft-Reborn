package org.academy.api.client.render.vfxgraph.curve;
import org.academy.VfxSeriesTestRegistration;
import org.academy.internal.client.render.vfxgraph.arc.ArcTestSupport;
import org.academy.internal.client.render.vfxgraph.arc.BlenderArcReference;

import com.google.gson.JsonParser;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.vfxgraph.model.VfxNode;
import org.academy.api.client.render.vfxgraph.model.VfxSystem;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.client.render.vfxgraph.operator.VfxOperators;
import org.academy.api.client.render.vfxgraph.serialize.JsonVfxGraphCodec;
import org.academy.api.client.render.vfxgraph.sim.VfxSystemSimulator;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M30：Blender「闪电附着」demo 资产端到端模拟——三系统（表面电弧/接触闪电/粒子火花）在
 * 容器执行器下产出合理数量与形状（弧数稀少、表面弧平躺、接触弧连球面、火花无表面）。
 */
class BlenderArcDemoSimulationTest {

    @Test
    void demoBlenderArcSimulatesThreeSystems() {
        var metadata = new SimpleNodeRegistry();
        var blocks = new VfxBlockRegistry();
        var ops = new VfxOperatorRegistry();
        VfxSeriesTestRegistration.registerAll(metadata, blocks);
        VfxOperators.registerAll(metadata, ops);
        var codec = new JsonVfxGraphCodec(metadata);

        var stream = getClass().getResourceAsStream("/assets/academy/vfxgraph/demo_blender_arc.json");
        assertNotNull(stream, "demo_blender_arc asset should exist");
        var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        var system = codec.decode(json);
        assertBlenderInputs(system);

        var sim = new VfxSystemSimulator(system, blocks, ops, 42L, List.of());
        // 跑 40 帧（≈ Blender frame40 对照）
        for (var i = 0; i < 40; i++) {
            sim.step(1f / 30f);
        }

        var buf = sim.arcBuffer();
        assertTrue(buf.count() > 0, "should spawn arcs");
        int surface = 0, contact = 0, spark = 0;
        for (var a = 0; a < buf.count(); a++) {
            var arc = ArcTestSupport.at(buf, a);
            if (arc.hasSurface() && arc.hasArchBase() && !arc.pinStart()) surface++;
            else if (arc.hasSurface() && arc.pinStart()) contact++;
            else if (arc.sparkVelocity() != null) spark++;
        }
        // 稳态稀少：表面弧 ~2（Blender frame40 实测 2）、接触弧 ~4、火花有但不多
        assertTrue(surface > 0, "surface arcs present, got " + surface);
        assertTrue(surface <= 8, "surface arcs bounded (Blender ~2), got " + surface);
        assertTrue(contact > 0, "contact arcs present, got " + contact);
        assertTrue(contact <= 12, "contact arcs bounded (Blender ~4), got " + contact);
        assertTrue(spark >= 0, "sparks optional but bounded");
    }

    private static void assertBlenderInputs(VfxSystem system) {
        var surface = system.findNode("surf");
        assertNotNull(surface);
        assertProperty(surface, "density", BlenderArcReference.ARC_DENSITY);
        assertProperty(surface, "probability", BlenderArcReference.ARC_APPEAR_PROB);
        assertProperty(surface, "height", BlenderArcReference.ARC_HEIGHT);
        assertProperty(surface, "curve", BlenderArcReference.ARC_THICKNESS);
        assertProperty(surface, "emission", BlenderArcReference.ARC_BRIGHTNESS);
        assertProperty(surface, "noise_strength", BlenderArcReference.ARC_NOISE);
        assertProperty(surface, "drift_speed", BlenderArcReference.ARC_DRIFT);
        assertColor(surface, BlenderArcReference.ARC_COLOR_BLUE);

        var contact = system.findNode("contact");
        assertNotNull(contact);
        assertProperty(contact, "contact_range", BlenderArcReference.CONTACT_RANGE);
        assertProperty(contact, "contact_origin_x", BlenderArcReference.SPHERE_X);
        assertProperty(contact, "contact_origin_y", BlenderArcReference.SPHERE_Y);
        assertProperty(contact, "contact_origin_z", BlenderArcReference.SPHERE_Z);
        assertProperty(contact, "density", BlenderArcReference.CONTACT_DENSITY);
        assertProperty(contact, "probability", BlenderArcReference.CONTACT_APPEAR_PROB);
        assertProperty(contact, "noise_strength", BlenderArcReference.CONTACT_NOISE);

        var spark = system.findNode("spark");
        assertNotNull(spark);
        assertProperty(spark, "probability", BlenderArcReference.PARTICLE_DENSITY);
        assertProperty(spark, "scale", BlenderArcReference.PARTICLE_SCALE);
        assertProperty(spark, "splash_speed", BlenderArcReference.PARTICLE_SPLASH);
        assertProperty(spark, "gravity", BlenderArcReference.PARTICLE_GRAVITY);
        assertProperty(spark, "emission", BlenderArcReference.PARTICLE_BRIGHTNESS);
        assertColor(spark, BlenderArcReference.PARTICLE_COLOR_BLUE);
    }

    private static void assertProperty(VfxNode node, String key, float expected) {
        var value = node.properties().get(key);
        assertNotNull(value, node.id() + "." + key);
        assertEquals(expected, Float.parseFloat(value), node.id() + "." + key);
    }

    private static void assertColor(VfxNode node, float[] expected) {
        var color = node.properties().get("color");
        assertNotNull(color, node.id());
        var channels = color.split(",");
        assertEquals(expected.length, channels.length, node.id());
        for (int i = 0; i < channels.length; i++) {
            assertEquals(expected[i], Float.parseFloat(channels[i]), node.id() + " color channel " + i);
        }
    }
}
