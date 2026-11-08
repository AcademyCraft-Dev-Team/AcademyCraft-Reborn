package org.academy.api.client.render.vfxgraph.runtime;

import java.util.List;
import java.util.Map;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.vfxgraph.GraphEffect;
import org.academy.api.client.render.vfxgraph.model.*;
import org.academy.api.client.render.vfxgraph.nodes.*;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.common.arc.ArcPath;
import org.academy.api.common.arc.path.LinePath;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CurveStripBoundsTest {
    @Test void globalBudgetCountsAllMainOutputsAndBloomAndRechecksRetainedPausedGeometry() {
        var blocks = new VfxBlockRegistry();
        VfxBlocks.registerAll(new SimpleNodeRegistry(), blocks);
        var spawn = new VfxBlock("strip", "vfx.block.bound_path_strip", Map.of("max_points", "2"), List.of());
        var core = new VfxBlock("core", "vfx.block.output_curve_strip", Map.of("blend", "translucent"), List.of());
        var glow = new VfxBlock("glow", "vfx.block.output_curve_strip", Map.of("blend", "glow"), List.of());
        var hidden = new VfxBlock("hidden", "vfx.block.output_curve_strip", Map.of("layer", "other"), List.of());
        var system = new VfxSystem("budget", List.of(
                new VfxContext("spawn", VfxContextType.SPAWN, "", List.of(spawn), 0, 0),
                new VfxContext("output", VfxContextType.OUTPUT, "", List.of(core, glow, hidden), 0, 0)),
                List.of(), List.of(new VfxFlowEdge("spawn", "output")), List.of(), List.of(), List.of());
        var effect = GraphEffect.container(system, blocks, new VfxOperatorRegistry(), List.of());
        effect.setArcSource("paths", time -> List.of(new ArcPath(new LinePath(new Vector3f(), new Vector3f(10, 0, 0)),
                List.of(), 2, List.of())));
        effect.tick(.01f);
        // One segment is six vertices. Core draws once, GLOW draws in both main and bloom.
        assertEquals(18, effect.curveStripFrameVertexCount());
        var budget = new EffectBudget();
        assertEquals(120000, budget.maxCurveStripVerticesPerFrame());
        budget.setMaxCurveStripVerticesPerFrame(18);
        budget.beginCurveStripFrame();
        assertTrue(budget.tryReserveCurveStripVertices(effect.curveStripFrameVertexCount()));
        assertFalse(budget.tryReserveCurveStripVertices(effect.curveStripFrameVertexCount()));
        assertEquals(18, budget.curveStripVerticesReserved());
        assertEquals(18, budget.curveStripVerticesRejected());
        // A paused frame retains its strip buffer, but starts a fresh, potentially smaller limit.
        budget.setMaxCurveStripVerticesPerFrame(17);
        budget.beginCurveStripFrame();
        assertFalse(budget.tryReserveCurveStripVertices(effect.curveStripFrameVertexCount()));
        assertEquals(0, budget.curveStripVerticesReserved());
        assertEquals(18, budget.curveStripVerticesRejected());
        budget.setMaxCurveStripVerticesPerFrame(36);
        budget.beginCurveStripFrame();
        assertTrue(budget.tryReserveCurveStripVertices(effect.curveStripFrameVertexCount()));
        assertTrue(budget.tryReserveCurveStripVertices(effect.curveStripFrameVertexCount()));
        assertEquals(36, budget.curveStripVerticesReserved());
    }

    @Test void longStripsExpandConservativeBoundsAndKeepBindingsAfterReload() {
        var blocks = new VfxBlockRegistry();
        VfxBlocks.registerAll(new SimpleNodeRegistry(), blocks);
        var spawn = new VfxBlock("strip", "vfx.block.bound_path_strip", Map.of("width", "2"), List.of());
        var output = new VfxBlock("out", "vfx.block.output_curve_strip", Map.of("width_scale", "3"), List.of());
        var system = new VfxSystem("bounds", List.of(
                new VfxContext("spawn", VfxContextType.SPAWN, "", List.of(spawn), 0, 0),
                new VfxContext("output", VfxContextType.OUTPUT, "", List.of(output), 0, 0)),
                List.of(), List.of(new VfxFlowEdge("spawn", "output")), List.of(), List.of(), List.of());
        var effect = new ActiveEffect("bounds", system, new VfxNodeRegistry(), blocks,
                new VfxOperatorRegistry(), new Vector3f());
        effect.bindArcs("paths", time -> List.of(new ArcPath(new LinePath(new Vector3f(),
                new Vector3f(60, 0, 0)), List.of(), 2, List.of())));
        effect.setScale(2);
        effect.tick(.01f);
        assertTrue(effect.cullingRadius(8) >= 126);
        effect.setCullingSphere(new Vector3f(20, 0, 0), 1);
        assertTrue(effect.cullingRadius(8) >= 146);
        effect.reload(system);
        effect.tick(.01f);
        assertTrue(effect.cullingRadius(8) >= 146);
        var budget = new EffectBudget();
        budget.setMaxCurveStripPointsPerEffect(Integer.MAX_VALUE);
        assertEquals(4096, budget.maxCurveStripPointsPerEffect());
        budget.setMaxCurveStripPointsPerEffect(-1);
        assertEquals(0, budget.maxCurveStripPointsPerEffect());
    }
}
