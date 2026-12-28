package org.academy.api.client.render.vfxgraph.render;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import net.minecraft.resources.Identifier;
import org.academy.VfxSeriesTestRegistration;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.block.BlockGeometryBuffer;
import org.academy.api.client.render.vfxgraph.block.BlockGeometryFrame;
import org.academy.api.client.render.vfxgraph.curve.CurveBuffer;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.runtime.EffectBudget;
import org.academy.api.client.render.vfxgraph.runtime.TemporalGraphFrame;
import org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike.DirStrike;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VfxOutputRegressionTest {
    private final VfxGraphManager manager = VfxGraphManager.INSTANCE;

    @BeforeEach
    void setup() {
        VfxSeriesTestRegistration.install();
        manager.init();
        manager.clearEffects();
        manager.invalidateAll();
    }

    @AfterEach
    void close() {
        manager.close();
    }

    @Test
    void arcAndStripPassesRespectStraightAlpha() {
        for (var spec : load("sky_strike_storm")) {
            if (spec.geometry() != RenderSpec.Geometry.ARC) continue;
            var main = VfxGraphRenderer.arcTubePipeline(spec, false);
            var bloom = VfxGraphRenderer.arcTubePipeline(spec, true);
            var mainTarget = main.getColorTargetStates().getFirst();
            assertNotNull(mainTarget);
            assertEquals(BlendFunction.TRANSLUCENT, mainTarget.blendFunction().orElseThrow());
            var bloomTarget = bloom.getColorTargetStates().getFirst();
            assertNotNull(bloomTarget);
            assertEquals(BlendFunction.ADDITIVE, bloomTarget.blendFunction().orElseThrow());
        }
        var strip = load("white_wing_slash").stream().filter(s -> s.geometry() == RenderSpec.Geometry.CURVE_STRIP
                && s.blend() != RenderSpec.Blend.TRANSLUCENT).findFirst().orElseThrow();
        assertEquals(BlendFunction.LIGHTNING, VfxGraphRenderer.blendFor(strip));
    }

    @Test
    void replayUsesCapturedPostEffectsEvenWithoutBloom() {
        load("distortion_ring");
        var distortion = manager.activeEffects().getLast();
        distortion.effect().setLiveParam("distortion_strength", Value.of(.37f));
        distortion.effect().setLiveParam("distortion_ring_width", Value.of(.18f));
        distortion.effect().setLiveParam("distortion_edge_blur", Value.of(.09f));
        var ring = TemporalGraphFrame.capture(distortion, new EffectBudget());
        distortion.effect().setLiveParam("distortion_strength", Value.of(0f));
        assertEquals(new RenderSpec.DistortionRing(.37f, .18f, .09f), ring.rings().getFirst().settings());
        load("sky_strike_flash");
        var flash = manager.activeEffects().getLast();
        flash.effect().setLiveParam("flash_cap", Value.of(.25f));
        var live = flash.effect().buffer();
        live.setColor(live.spawn(), 1, 1, 1, .55f);
        var frame = TemporalGraphFrame.capture(flash, new EffectBudget());
        live.kill(0);
        flash.effect().setLiveParam("flash_cap", Value.of(0f));
        assertNotNull(frame.flash());
        assertSame(frame.particles(), frame.flash().buffer());
        assertEquals(.55f, frame.flash().buffer().alpha(0));
        assertEquals(.25f, frame.flash().cap());
    }

    @Test
    void compactLittleEndianVerticesWithoutAdvancingSharedFrame() {
        var input = ByteBuffer.allocateDirect(44).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : new float[]{12.5f, -3f, 19f, .2f, .5f, .8f, 1f, .25f, .75f}) input.putFloat(value);
        input.putShort((short) 240).putShort((short) 32).putInt(0x12345678).flip();
        var geometry = new BlockGeometryBuffer();
        geometry.setFrame(new BlockGeometryFrame(new @Nullable ByteBuffer[]{null, input}, new int[]{0, 1}));
        var output = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN);
        VfxGraphRenderer.compactBlockMeshVertices(geometry, output, new Vector3f(2, -5, 7));
        assertEquals(0, input.position());
        output.flip();
        for (float value : new float[]{10.5f, 2f, 12f, .2f, .5f, .8f, 1f, .25f, .75f}) {
            assertEquals(value, output.getFloat());
        }
        assertEquals(240, output.getShort());
        assertEquals(32, output.getShort());
    }

    @ParameterizedTest
    @ValueSource(strings = {"sky_strike_storm", "sky_strike_thunderclap"})
    void separateArcMeshesAndUniformsForEachOutput(String asset) {
        var specs = load(asset);
        var curves = new CurveBuffer();
        addCurve(curves, "electrical_attachment");
        var attachment = VfxGraphRenderer.arcOutputs(curves, specs, false);
        assertEquals(1, attachment.size());
        assertEquals("electrical_attachment", attachment.getFirst().spec().layer());
        addCurve(curves, "sky_current");
        addCurve(curves, "sky_current");
        for (var bloom : List.of(true, false)) {
            var outputs = VfxGraphRenderer.arcOutputs(curves, specs, bloom);
            assertEquals(2, outputs.size());
            var current = outputs.getFirst();
            var secondary = outputs.getLast();
            assertSame(specs.get(current.index()), current.spec());
            assertSame(specs.get(secondary.index()), secondary.spec());
            assertNotEquals(current.slot(), secondary.slot());
            assertEquals("sky_current", current.spec().layer());
            assertEquals("electrical_attachment", secondary.spec().layer());
            assertNotEquals(current.spec().fragmentShader(), secondary.spec().fragmentShader());
            assertNotEquals(current.spec().arc().emission(), secondary.spec().arc().emission());
            assertEquals(attachment.getFirst().indices(), secondary.indices());
            assertTrue(current.indices() > 0 && secondary.indices() > 0);
            assertEquals(RenderSpec.Blend.GLOW, secondary.spec().blend());
        }
    }

    private static void addCurve(CurveBuffer curves, String layer) {
        var curve = curves.add();
        curve.setLayer(layer);
        curve.addPoint(0, 0, 0, .1f, 0);
        curve.addPoint(0, 1, 0, .1f, 0);
    }

    @Test
    void kineticImpactBuildsSimulatorWithResolvedAssets() {
        var specs = load("kinetic_throw_impact");
        assertEquals(2, specs.size());
        assertNotNull(specs.getFirst().texture());
        for (var spec : specs) {
            var vertex = spec.vertexShader();
            var fragment = spec.fragmentShader();
            assertNotNull(getClass().getResource("/assets/" + vertex.getNamespace() + "/shaders/" + vertex.getPath() + ".vsh"));
            assertNotNull(getClass().getResource("/assets/" + fragment.getNamespace() + "/shaders/" + fragment.getPath() + ".fsh"));
            var texture = spec.texture();
            if (texture != null) {
                assertNotNull(getClass().getResource("/assets/" + texture.getNamespace() + "/" + texture.getPath()));
            }
        }
        manager.tick(1f / 60);
        assertTrue(manager.activeEffects().getFirst().effect().buffer().count() > 0);
    }

    private List<RenderSpec> load(String name) {
        var id = Identifier.fromNamespaceAndPath("academy", "vfxgraph/" + name);
        return manager.spawn(id, new Vector3f()).specs();
    }

    @Test
    void dirStrikeAttachesOnceAfterClearOrClose() {
        DirStrike.Client.DirStrikeGroundVfxClient.register();
        var initial = manager.activeEffects().getFirst();
        DirStrike.Client.DirStrikeGroundVfxClient.register();
        assertEquals(1, manager.effectCount());
        manager.clearEffects();
        DirStrike.Client.DirStrikeGroundVfxClient.register();
        var replacement = manager.activeEffects().getFirst();
        assertNotSame(initial, replacement);
        manager.close();
        manager.init();
        DirStrike.Client.DirStrikeGroundVfxClient.register();
        assertNotSame(replacement, manager.activeEffects().getFirst());
        assertEquals(1, manager.effectCount());
    }
}
