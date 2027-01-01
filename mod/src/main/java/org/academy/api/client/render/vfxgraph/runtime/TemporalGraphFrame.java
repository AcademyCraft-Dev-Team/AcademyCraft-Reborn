package org.academy.api.client.render.vfxgraph.runtime;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.academy.api.client.render.vfxgraph.GraphEffect;
import org.academy.api.client.render.vfxgraph.curve.CurveBuffer;
import org.academy.api.client.render.vfxgraph.instance.InstanceGeometryBuffer;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.render.RenderSpec;
import org.academy.api.client.render.vfxgraph.render.VfxGraphRenderer;
import org.academy.api.client.render.vfxgraph.render.WorldTransform;
import org.academy.api.client.render.vfxgraph.sim.CurveStripBuffer;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.List;

public record TemporalGraphFrame(List<RenderSpec> specs, WorldTransform transform, ParticleBuffer particles,
                                 @Nullable CurveBuffer arcs, @Nullable InstanceGeometryBuffer instances,
                                 List<Ring> rings,
                                 VfxGraphRenderer.@Nullable ScreenFlashSource flash,
                                 Vector3f center, float radius, float distance, float farPlane,
                                 boolean alwaysVisible) {
    public static TemporalGraphFrame capture(ActiveEffect effect, EffectBudget budget) {
        var graph = effect.effect();
        var arcs = graph.arcBuffer();
        var particles = graph.buffer().snapshot();
        var instances = graph.instanceGeometry();
        var rings = effect.specs().stream().filter(s -> s.geometry() == RenderSpec.Geometry.DISTORTION_RING)
                .map(s -> new Ring(s, effect.distortionRing(s))).toList();
        var flash = effect.specs().stream().anyMatch(s -> s.geometry() == RenderSpec.Geometry.SCREEN_FLASH)
                ? new VfxGraphRenderer.ScreenFlashSource(particles, effect.specs(), effect.flashCap()) : null;
        return new TemporalGraphFrame(effect.specs(), effect.worldTransform(), particles,
                arcs == null || arcs.count() == 0 ? null : arcs.renderSnapshot(),
                instances == null || instances.isEmpty() ? null : instances.snapshot(), rings, flash,
                new Vector3f(effect.cullingCenter()), effect.cullingRadius(budget.effectRadius()),
                effect.renderDistance(budget.maxRenderDistance()), effect.minimumFarPlane(),
                effect.alwaysVisible());
    }

    public static long estimatedBytes(GraphEffect graph) {
        var arcs = graph.arcBuffer();
        int particles = graph.buffer().count();
        var strips = graph.buffer().strips();
        long bytes = 2_048L + particles * 244L + strips.count() * 192L + strips.pointCount() * 44L;
        if (arcs != null && arcs.count() > 0) {
            bytes += Math.max(4L, 2L * arcs.count()) * 1_280L;
            for (int i = 0; i < arcs.count(); i++) bytes += 80L * arcs.arc(i).size();
        }
        var instances = graph.instanceGeometry();
        return instances == null ? bytes : bytes + instances.byteSize();
    }

    public CurveStripBuffer curveStrips() {
        return particles.strips();
    }

    public boolean visible(GraphCamera camera, EffectBudget budget) {
        return alwaysVisible || (budget.shouldRender(camera.position(), center, radius, distance)
                && budget.sphereInFrustum(camera.projection(), camera.viewRotation(), camera.position(), center, radius));
    }

    public boolean feedsBloom() {
        return specs.stream().anyMatch(RenderSpec::feedsBloom);
    }

    public void draw(GpuTextureView target, @Nullable GpuTextureView depth, GraphCamera camera,
                     VfxGraphRenderer renderer, boolean glow) {
        renderer.clearGeometry();
        renderer.setArcBuffer(arcs);
        renderer.setInstanceGeometry(instances);
        try {
            renderer.render(target, depth, particles, camera, false, specs, transform, glow);
        } finally {
            renderer.clearGeometry();
        }
    }

    public record Ring(RenderSpec spec, RenderSpec.DistortionRing settings) {
    }
}
