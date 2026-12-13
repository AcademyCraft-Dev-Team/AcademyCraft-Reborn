package org.academy.internal.client.render.vfx;

import com.mojang.blaze3d.textures.GpuTextureView;
import org.academy.api.client.render.vfxgraph.GraphEffect;
import org.academy.api.client.render.vfxgraph.arc.ArcBuffer;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.render.RenderSpec;
import org.academy.api.client.render.vfxgraph.render.VfxGraphRenderer;
import org.academy.api.client.render.vfxgraph.render.WorldTransform;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.EffectBudget;
import org.academy.api.client.render.vfxgraph.sim.CurveStripBuffer;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** Camera-independent draw inputs. No live graph, actor, supplier or GPU resource survives a capture. */
public record TemporalGraphFrame(List<RenderSpec> specs, WorldTransform transform, ParticleBuffer particles,
                                 @Nullable ArcBuffer arcs, @Nullable CurveStripBuffer strips,
                                 Vector3f center, float radius, float distance, float farPlane,
                                 boolean alwaysVisible, long stripVertices) {
    public static TemporalGraphFrame capture(ActiveEffect effect, EffectBudget budget) {
        var graph = effect.effect();
        var arcs = graph.arcBuffer();
        var strips = graph.stripBuffer();
        return new TemporalGraphFrame(effect.specs(), effect.worldTransform(), graph.buffer().snapshot(),
                arcs == null || arcs.count() == 0 ? null : arcs.renderSnapshot(),
                strips == null || strips.count() == 0 ? null : strips.renderSnapshot(),
                new Vector3f(effect.cullingCenter()), effect.cullingRadius(budget.effectRadius()),
                effect.renderDistance(budget.maxRenderDistance()), effect.minimumFarPlane(),
                effect.alwaysVisible(), graph.curveStripFrameVertexCount());
    }

    /** Bound allocations before copying. Arc arrays grow by powers of two, including spare curves. */
    public static long estimatedBytes(GraphEffect graph) {
        var arcs = graph.arcBuffer();
        var strips = graph.stripBuffer();
        int particles = graph.buffer().count();
        long bytes = 2_048L + particles * 208L;
        if (arcs != null && arcs.count() > 0) {
            bytes += Math.max(4L, 2L * arcs.count()) * 1_280L;
            for (int i = 0; i < arcs.count(); i++) bytes += 80L * arcs.arc(i).size();
        }
        if (strips != null) bytes += 192L * strips.count() + 44L * strips.pointCount();
        return bytes;
    }

    public boolean visible(GraphCamera camera, EffectBudget budget) {
        return (alwaysVisible || (budget.shouldRender(camera.position(), center, radius, distance)
                && budget.sphereInFrustum(camera.projection(), camera.viewRotation(), camera.position(), center, radius)))
                && budget.tryReserveCurveStripVertices(stripVertices);
    }

    public boolean feedsBloom() {
        return specs.stream().anyMatch(RenderSpec::feedsBloom);
    }

    public void draw(GpuTextureView target, @Nullable GpuTextureView depth, GraphCamera camera,
                     VfxGraphRenderer renderer, boolean glow) {
        renderer.setArcBuffer(arcs);
        renderer.setCurveStripBuffer(strips);
        try {
            renderer.render(target, depth, particles, camera, false, specs, transform, glow);
        } finally {
            renderer.setArcBuffer(null);
            renderer.setCurveStripBuffer(null);
        }
    }
}
