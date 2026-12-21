package org.academy.api.client.render.vfx;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.post.PostEffect;
import org.academy.api.client.render.vfx.lightning.ArcExecutor;
import org.academy.api.common.profiler.AcademyProfiler;
import org.academy.internal.client.time.TemporalEffectHistory;
import org.academy.internal.client.time.TemporalReplayClient;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * @deprecated use {@link org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager}
 */
@Deprecated(since = "0.0.4")
public final class VfxManager {
    public static final VfxManager INSTANCE = new VfxManager();

    private final Set<Vfx> activeEffects = new LinkedHashSet<>();
    private final VfxFrameData frameData = new VfxFrameData();
    private final MainRenderContext renderContext = new MainRenderContext();
    private boolean initialized;

    private VfxManager() {
    }

    public void init() {
        if (initialized) return;
        var device = RenderSystem.getDevice();
        VfxRegistry.forEachRenderer(renderer -> renderer.init(device));
        ArcExecutor.get();
        initialized = true;
    }

    public void close() {
        if (!initialized) return;
        VfxRegistry.forEachRenderer(VfxRenderer::close);
        clearEffects();
        frameData.clear();
        ArcExecutor.shutdownAndReset();
        initialized = false;
    }

    public void spawn(Vfx effect) {
        activeEffects.add(effect);
    }

    public void clearEffects() {
        activeEffects.clear();
        TemporalEffectHistory.clearVisuals();
    }

    public void sampleFrame(VfxFrameContext ctx) {
        frameData.clear();
        renderContext.update(ctx);
        boolean temporal = TemporalReplayClient.active();
        if (temporal) TemporalEffectHistory.beginVisuals();
        var iterator = activeEffects.iterator();
        while (iterator.hasNext()) {
            var effect = iterator.next();
            effect.update(ctx.dt(), ctx);
            if (!effect.isAlive()) {
                iterator.remove();
                continue;
            }
            effect.sample(ctx, frameData);
        }
        if (temporal) TemporalEffectHistory.replayVisuals(ctx.partialTick(), frameData);
    }

    public void renderFrame() {
        if (!initialized) return;
        if (frameData.isEmpty()) return;
        AcademyProfiler.runZone("academy.vfx.frame", () -> {
            AcademyProfiler.runZone("academy.vfx.translucent", () ->
                    VfxRegistry.renderPhase(VfxPhase.WORLD_TRANSLUCENT, frameData, renderContext));
            AcademyProfiler.runZone("academy.vfx.top", () ->
                    VfxRegistry.renderPhase(VfxPhase.WORLD_ALWAYS_ON_TOP, frameData, renderContext));
            AcademyProfiler.runZone("academy.vfx.screen", () ->
                    VfxRegistry.renderPhase(VfxPhase.SCREEN_SPACE_POST, frameData, renderContext));
            if (!hasPhaseData(VfxPhase.WORLD_GLOW)) {
                frameData.clear();
            }
        });
    }

    public void submitWorldGeometry(PoseStack poseStack, SubmitNodeCollector output) {
        if (!initialized || frameData.isEmpty()) return;
        VfxRegistry.submitWorldGeometry(frameData, renderContext, poseStack, output);
    }

    public void renderAfterSkyFrame() {
        if (!initialized || frameData.isEmpty()) return;
        AcademyProfiler.runZone("academy.vfx.after_sky", () ->
                VfxRegistry.renderPhase(VfxPhase.WORLD_AFTER_SKY, frameData, renderContext));
    }

    public boolean hasGlowData() {
        return hasPhaseData(VfxPhase.WORLD_GLOW);
    }

    public void renderGlowFrame(GpuTextureView color, @Nullable GpuTextureView depth) {
        if (!initialized) return;
        renderContext.setBloomInput(color, depth);
        try {
            AcademyProfiler.runZone("academy.vfx.glow", () ->
                    VfxRegistry.renderPhase(VfxPhase.WORLD_GLOW, frameData, renderContext));
        } finally {
            renderContext.setBloomInput(null, null);
            frameData.clear();
        }
    }

    private boolean hasPhaseData(VfxPhase phase) {
        for (var registration : VfxRegistry.entries()) {
            if (registration.phase() != phase) continue;
            var bucket = frameData.get(registration.dataType());
            if (bucket != null && !bucket.isEmpty()) return true;
        }
        return false;
    }

    private static final class MainRenderContext implements VfxRenderContext {
        private final Vector3f cameraPos = new Vector3f();
        private Vec3 cameraPosition = Vec3.ZERO;
        private final Quaternionf cameraOrientation = new Quaternionf();
        private final Matrix4f projectionMatrix = new Matrix4f();
        private final Matrix4f viewRotationMatrix = new Matrix4f();
        private @Nullable GpuBufferSlice projectionUniform;
        private @Nullable GpuTextureView bloomInputColor;
        private @Nullable GpuTextureView bloomInputDepth;
        private float gameTime;

        void update(VfxFrameContext frame) {
            gameTime = frame.gameTime();
            cameraPos.set(frame.camera().pos());
            cameraPosition = frame.cameraPosition();
            cameraOrientation.set(frame.camera().orientation());
            projectionMatrix.set(frame.camera().projectionMatrix());
            viewRotationMatrix.set(frame.camera().viewRotationMatrix());
            projectionUniform = frame.camera().projectionUniform();
        }

        void setBloomInput(@Nullable GpuTextureView color, @Nullable GpuTextureView depth) {
            bloomInputColor = color;
            bloomInputDepth = depth;
        }

        @Override
        public GpuDevice device() {
            return RenderSystem.getDevice();
        }

        @Override
        public float gameTime() {
            return gameTime;
        }

        @Override
        public Vec3 cameraPosition() {
            return cameraPosition;
        }

        @Override
        public Vector3f cameraPos() {
            return cameraPos;
        }

        @Override
        public Quaternionf cameraOrientation() {
            return cameraOrientation;
        }

        @Override
        public Matrix4f viewRotationMatrix() {
            return viewRotationMatrix;
        }

        @Override
        public GpuBufferSlice projectionUniform() {
            var captured = projectionUniform;
            if (captured != null) return captured;
            return Render.Buffers.getInstance().getProjectionUB(projectionMatrix).slice();
        }

        @Override
        public @Nullable GpuTextureView mainColor() {
            return Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTextureView();
        }

        @Override
        public @Nullable GpuTextureView mainDepth() {
            return Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTextureView();
        }

        @Override
        public @Nullable GpuTextureView bloomInputColor() {
            return bloomInputColor;
        }

        @Override
        public @Nullable GpuTextureView bloomInputDepth() {
            return bloomInputDepth;
        }

        @Override
        public @Nullable GpuTextureView sceneColor() {
            return PostEffect.MAIN_SCENE.getColorTextureView();
        }
    }
}
