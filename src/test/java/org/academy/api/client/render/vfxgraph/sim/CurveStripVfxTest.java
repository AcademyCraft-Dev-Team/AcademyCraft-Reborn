package org.academy.api.client.render.vfxgraph.sim;

import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.graph.type.Curve;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.model.*;
import org.academy.api.client.render.vfxgraph.nodes.BoundPathStripEmitter;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlocks;
import org.academy.api.common.arc.ArcPath;
import org.academy.api.common.arc.path.CirclePath;
import org.academy.api.common.arc.path.LinePath;
import org.academy.api.common.arc.path.PolylinePath;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CurveStripVfxTest {
    @Test void registeredContainerReplacesLiveGeometryAndReleasesAnEmptySource() {
        var registry = new VfxBlockRegistry();
        var metadata = new SimpleNodeRegistry();
        VfxBlocks.registerAll(metadata, registry);
        var spawn = new VfxBlock("strip", "vfx.block.bound_path_strip", Map.of("source", "blades"), List.of());
        var output = new VfxBlock("out", "vfx.block.output_curve_strip", Map.of(), List.of());
        var system = new VfxSystem("strip", List.of(
                new VfxContext("spawn", VfxContextType.SPAWN, "", List.of(spawn), 0, 0),
                new VfxContext("output", VfxContextType.OUTPUT, "", List.of(output), 0, 0)),
                List.of(), List.of(new VfxFlowEdge("spawn", "output")), List.of(), List.of(), List.of());
        var simulator = new VfxSystemSimulator(system, registry, 1, List.of());
        var source = new AtomicReference<>(List.of(line(2)));
        simulator.setArcSource("blades", time -> source.get());
        for (int frame = 0; frame < 100; frame++) {
            source.set(List.of(line(2 + frame)));
            simulator.step(1f / 60);
            assertEquals(1, simulator.stripBuffer().count());
            var strip = simulator.stripBuffer().strip(0);
            assertEquals(2 + frame, strip.x(strip.size() - 1), .0001);
            assertEquals(1, strip.red());
            assertEquals(1, strip.green());
            assertEquals(1, strip.blue());
            assertEquals(0, simulator.buffer().count());
        }
        source.set(List.of());
        simulator.step(.01f);
        assertEquals(0, simulator.stripBuffer().count());
    }

    @Test void closedCirclePreservesSurfaceNormalAndWeldsTheFinalCrossSection() {
        var context = context(Map.of(), Map.of());
        context.setArcSources(Map.of("paths", time -> List.of(new ArcPath(
                new CirclePath(new Vector3f(), new Vector3f(0, 1, 0), 4), List.of(), 4, List.of()))));
        BoundPathStripEmitter.create(block(Map.of("width", "2", "max_points", "48")))
                .step(new ParticleBuffer(), context);
        var strip = context.strips().strip(0);
        assertTrue(strip.closed());
        assertEquals(48, strip.size());
        int last = strip.size() - 1;
        assertEquals(strip.x(0), strip.x(last));
        assertEquals(strip.z(0), strip.z(last));
        assertEquals(strip.sideX(0), strip.sideX(last));
        assertEquals(strip.halfWidth(0), strip.halfWidth(last));
        assertEquals(1, strip.normalY(10), .0001);
        assertEquals(1, strip.u(last));
        assertTrue(context.strips().radius(2) >= 6);
    }

    @Test void liveWidthOpacityColorAndTipCurveUseTheExistingBindings() {
        var profile = new Curve(List.of(new Curve.Keyframe(0, 1), new Curve.Keyframe(1, 0)));
        var context = context(Map.of("tip", profile), Map.of("width", Value.of(2f),
                "opacity", Value.of(.4f), "tint", Value.color(.9f, .8f, .7f, 1)));
        context.setArcSources(Map.of("paths", time -> List.of(line(5))));
        BoundPathStripEmitter.create(block(Map.of("width_param", "width", "opacity_param", "opacity",
                "color_param", "tint", "width_curve", "tip"))).step(new ParticleBuffer(), context);
        var strip = context.strips().strip(0);
        assertEquals(1, strip.halfWidth(0), .0001);
        assertEquals(0, strip.halfWidth(strip.size() - 1), .0001);
        assertEquals(.4f, strip.alpha(), .0001);
        assertEquals(.8f, strip.green(), .0001);
    }

    @Test void perEffectPointBudgetResamplesCompletePathsAndCanDisableTheLayer() {
        var context = context(Map.of(), Map.of());
        context.strips().setPointBudget(10);
        context.setArcSources(Map.of("paths", time -> List.of(line(30), line(50))));
        var node = BoundPathStripEmitter.create(block(Map.of("max_points", "256")));
        node.step(new ParticleBuffer(), context);
        assertEquals(10, context.strips().pointCount());
        assertEquals(1, context.strips().count());
        var strip = context.strips().strip(0);
        assertEquals(30, strip.x(strip.size() - 1), .0001);
        context.strips().clear();
        context.strips().setPointBudget(0);
        node.step(new ParticleBuffer(), context);
        assertEquals(0, context.strips().count());
    }

    @Test void liveIntegerLodCapsTheFinalPolylineSamplesWithoutLosingItsEndpoint() {
        var parameters = new HashMap<String, Value>();
        parameters.put("lod", Value.of(6));
        var context = context(Map.of(), parameters);
        context.setArcSources(Map.of("paths", time -> List.of(new ArcPath(new PolylinePath(List.of(
                new Vector3f(), new Vector3f(15, 0, 0), new Vector3f(30, 0, 0))), List.of(), 8, List.of()))));
        var node = BoundPathStripEmitter.create(block(Map.of("max_points", "32", "max_points_param", "lod")));
        for (int limit : new int[]{6, 12, 1000, -1}) {
            parameters.put("lod", Value.of(limit));
            context.strips().clear();
            node.step(new ParticleBuffer(), context);
            var strip = context.strips().strip(0);
            assertEquals(Math.clamp(limit, 2, 32), strip.size());
            assertEquals(30, strip.x(strip.size() - 1), .0001);
        }
    }

    private static ArcPath line(float length) {
        return new ArcPath(new LinePath(new Vector3f(), new Vector3f(length, 0, 0)), List.of(), 4, List.of());
    }
    private static VfxBlock block(Map<String, String> properties) {
        return new VfxBlock("strip", "vfx.block.bound_path_strip", properties, List.of());
    }
    private static SimContext context(Map<String, Curve> curves, Map<String, Value> parameters) {
        return new SimContext(.016f, .1f, new Random(1), curves, Map.of(), parameters);
    }
}
