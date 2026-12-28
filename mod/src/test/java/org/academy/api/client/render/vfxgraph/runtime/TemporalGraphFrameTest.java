package org.academy.api.client.render.vfxgraph.runtime;

import org.academy.api.client.render.vfxgraph.model.VfxSystem;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.nodes.VfxNodeRegistry;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.client.render.vfxgraph.runtime.TemporalGraphFrame;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TemporalGraphFrameTest {
    @Test
    void detachedGeometrySurvivesStoppingAndReusingEveryLiveBuffer() {
        var system = new VfxSystem("test", List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        var active = new ActiveEffect("test", system, new VfxNodeRegistry(), new VfxBlockRegistry(),
                new VfxOperatorRegistry(), new Vector3f(1, 2, 3));
        active.setScale(2);
        active.setCullingSphere(new Vector3f(2, 2, 3), 12);
        active.setMinimumFarPlane(400);
        active.bind("progress", () -> fail("replay capture must not invoke live bindings"));
        var graph = active.effect();
        long emptyBytes = TemporalGraphFrame.estimatedBytes(graph);
        var particles = graph.buffer();
        int index = particles.spawn();
        particles.setPosition(index, 4, 5, 6);
        particles.setColor(index, .4f, .3f, .2f, .1f);
        particles.setLayer(index, (byte) 3);
        particles.setVelocity(index, 1, 2, 3);
        particles.setSurfaceNormal(index, 0, 1, 0);
        particles.strips().add(3, "feathers", 1, 1, 1, 1);
        active.setIgnoreSceneDepth(true);
        particles.pushTrail(index, 7, 8, 9);
        var arcs = graph.arcBuffer();
        assertNotNull(arcs);
        var arc = arcs.add();
        arc.addPoint(1, 2, 3, 4, 5, 6);
        arc.addPoint(2, 3, 4, 5, 6, 7);
        arc.setPa(1, .8f);
        arc.setLayer("beam");
        arc.setAge(.3f);
        arc.setLifetime(.6f);
        arc.setSeed(123);
        arc.setPoint(1, 10, 11, 12);
        arc.setEndCap(true);

        var frame = TemporalGraphFrame.capture(active, new EffectBudget());
        assertTrue(TemporalGraphFrame.estimatedBytes(graph) > emptyBytes);
        active.stop();
        active.setPosition(new Vector3f());
        active.setCullingSphere(new Vector3f(), 1);
        particles.kill(index);
        particles.strips().clear();
        particles.setPosition(particles.spawn(), -1, -2, -3);
        arcs.clear();
        arcs.add().addPoint(-1, -2, -3, 0, 0);

        assertEquals(new Vector3f(1, 2, 3), frame.transform().position());
        assertEquals(new Vector3f(2, 2, 3), frame.center());
        assertEquals(400, frame.farPlane());
        assertEquals(1, frame.particles().capacity());
        assertEquals(4, frame.particles().positionX(0));
        assertEquals(.1f, frame.particles().alpha(0));
        assertEquals(3, frame.particles().layer(0));
        assertEquals(3, frame.particles().velocityZ(0));
        assertTrue(frame.transform().ignoreSceneDepth());
        assertEquals(1, frame.particles().surfaceNormalY(0));
        assertSame(frame.particles().strips(), frame.curveStrips());
        assertEquals(3, frame.curveStrips().pointCount());
        assertEquals("feathers", frame.curveStrips().strip(0).layer());
        assertEquals(9, frame.particles().trailZ(0, 0));
        var savedArcs = frame.arcs();
        assertNotNull(savedArcs);
        var savedArc = savedArcs.arc(0);
        assertEquals(2, savedArc.size());
        assertEquals(.8f, savedArc.pa(1));
        assertEquals("beam", savedArc.layer());
        assertEquals(123, savedArc.seed());
        assertEquals(.3f, savedArc.age());
        assertEquals(12, savedArc.z(1));
        assertEquals(4, savedArc.baseZ(1));
        assertTrue(savedArc.endCap());
    }
}
