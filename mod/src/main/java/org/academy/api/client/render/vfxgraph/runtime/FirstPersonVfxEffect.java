package org.academy.api.client.render.vfxgraph.runtime;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyVisualServices;
import org.academy.api.client.render.gpu.GpuTextureView;
import org.academy.api.client.render.gpu.Graphics;
import org.academy.api.client.render.state.CameraRenderState;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.render.VfxGraphRenderer;
import org.academy.api.client.render.vfxgraph.shape.SurfaceSampler;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class FirstPersonVfxEffect implements AutoCloseable {
    private static final float NEAR_PLANE = 0.05f;
    private final ActiveEffect effect;
    private final VfxGraphRenderer renderer;
    private long lastNanos;

    public FirstPersonVfxEffect(ResourceLocation assetId, String samplerName, SurfaceSampler sampler) {
        effect = VfxGraphManager.INSTANCE.createDetached(assetId, new Vector3f());
        effect.bindSurfaceSampler(samplerName, sampler);
        renderer = new VfxGraphRenderer();
    }

    private static GraphCamera hudCamera(CameraRenderState state) {
        return GraphCamera.fromGameCamera(new Vector3f(), new Matrix4f(), hudProjection(state));
    }

    private static Matrix4f hudProjection(CameraRenderState state) {
        var window = Minecraft.getInstance().getWindow();
        var aspect = (float) window.getWidth() / Math.max(1, window.getHeight());
        var zeroToOne = Graphics.getDevice().getDeviceInfo().isZZeroToOne();
        return new Matrix4f().setPerspective((float) Math.toRadians(state.hudFov), aspect,
                state.depthFar, NEAR_PLANE, zeroToOne);
    }

    public boolean hasArcs() {
        var arcs = effect.effect().arcBuffer();
        return arcs != null && arcs.count() > 0;
    }

    public void render(GpuTextureView target, GpuTextureView depth, CameraRenderState state) {
        var minecraft = Minecraft.getInstance();
        renderer.beginFrame();
        var now = AcademyVisualServices.frameNanos();
        effect.bindReplaySubject(minecraft.player);
        effect.effect().setSpawnLimit(VfxGraphManager.INSTANCE.budget().maxParticlesPerEffect());
        var elapsed = VfxGraphManager.frameDelta(lastNanos, now, minecraft.isPaused());
        var dt = VfxGraphManager.scaledDelta(elapsed, AcademyVisualServices.rate(effect));
        lastNanos = now;
        if (dt > 0f) effect.tick(dt);
        effect.render(target, depth, hudCamera(state), renderer, false, false);
    }

    public void renderGlow(GpuTextureView target, GpuTextureView depth, CameraRenderState state) {
        effect.render(target, depth, hudCamera(state), renderer, false, true);
    }

    @Override
    public void close() {
        effect.stop();
        renderer.close();
    }
}
