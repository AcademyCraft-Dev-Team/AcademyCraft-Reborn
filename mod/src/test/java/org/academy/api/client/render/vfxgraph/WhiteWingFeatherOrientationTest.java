package org.academy.api.client.render.vfxgraph;

import org.academy.api.client.render.vfxgraph.curve.CurveEmission;
import org.academy.api.client.render.vfxgraph.curve.EffectCurveSource;
import org.academy.api.client.render.vfxgraph.model.VfxBlock;
import org.academy.api.client.render.vfxgraph.nodes.BoundPathStripEmitter;
import org.academy.api.client.render.vfxgraph.shape.FeatheredWingGeometry;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.academy.api.client.render.vfxgraph.sim.SimContext;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertTrue;

final class WhiteWingFeatherOrientationTest {
    @Test
    void featherStripsLieFlatInWingPlaneAndRotateRigidly() {
        var block = new VfxBlock("feathers", "vfx.block.bound_path_strip", Map.of(
                "source", "paths",
                "layer", "feathers",
                "width", "2",
                "opacity", "1",
                "max_paths", "64",
                "max_points", "16"
        ), List.of());
        var emitter = BoundPathStripEmitter.create(block);
        var pose = new FeatheredWingGeometry.Pose(1f, 0f, 0f, 0f, 0f);

        var identityBuffer = new ParticleBuffer(16);
        var identityContext = new SimContext(0.016f, 0.5f, new Random(1L));
        EffectCurveSource identitySource = (CurveEmission out, float time) ->
                FeatheredWingGeometry.emit(out, pose, 6, 4, 3, 12, new Matrix4f(), 1f);
        identityContext.setArcSources(Map.of("paths", identitySource));
        emitter.step(identityBuffer, identityContext);

        var strips = identityBuffer.strips();
        assertTrue(strips.count() > 0);
        for (var i = 0; i < strips.count(); i++) {
            var strip = strips.strip(i);
            for (var p = 0; p < strip.size(); p++) {
                assertTrue(Math.abs(strip.sideZ(p)) < 0.35f,
                        "Expected feather vane side vector in XY wing plane, got sideZ=" + strip.sideZ(p));
            }
        }

        var rotatedBuffer = new ParticleBuffer(16);
        var rotatedContext = new SimContext(0.016f, 0.5f, new Random(1L));
        var rotY90 = new Matrix4f().rotateY((float) (Math.PI / 2.0));
        EffectCurveSource rotatedSource = (CurveEmission out, float time) ->
                FeatheredWingGeometry.emit(out, pose, 6, 4, 3, 12, rotY90, 1f);
        rotatedContext.setArcSources(Map.of("paths", rotatedSource));
        emitter.step(rotatedBuffer, rotatedContext);

        var rotatedStrips = rotatedBuffer.strips();
        assertTrue(rotatedStrips.count() > 0);
        for (var i = 0; i < rotatedStrips.count(); i++) {
            var strip = rotatedStrips.strip(i);
            for (var p = 0; p < strip.size(); p++) {
                assertTrue(Math.abs(strip.sideX(p)) < 0.35f,
                        "Expected 90-degree Y-rotated feather vane side vector in ZY plane, got sideX=" + strip.sideX(p));
            }
        }
    }
}
