package org.academy.internal.client.render.effect;

import org.academy.api.client.render.gpu.Graphics;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.client.render.state.CameraRenderState;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.LinkedHashSet;
import java.util.Set;

public final class VfxContexts {
    private static final Set<TickingVfx> TICKING = new LinkedHashSet<>();
    private static final Set<FrameSampler> SAMPLERS = new LinkedHashSet<>();
    private static final Set<WorldEffect> WORLD_EFFECTS = new LinkedHashSet<>();

    @FunctionalInterface
    public interface WorldEffect {
        void submit(FrameContext context, PoseStack poses, SubmitNodeCollector output);
    }

    private VfxContexts() {
    }

    public static void register(TickingVfx effect) {
        TICKING.add(effect);
    }

    public static void register(FrameSampler sampler) {
        SAMPLERS.add(sampler);
    }

    public static void register(WorldEffect effect) {
        WORLD_EFFECTS.add(effect);
    }

    public static void submit(DeltaTracker deltaTracker, CameraRenderState cameraState,
                              PoseStack poses, SubmitNodeCollector output) {
        var frameProjection = FrameProjectionContext.currentCopy();
        var projection = frameProjection == null
                ? new Matrix4f(cameraState.projectionMatrix) : frameProjection;
        var pos = new Vector3f((float) cameraState.pos.x, (float) cameraState.pos.y, (float) cameraState.pos.z);
        var partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
        var level = Minecraft.getInstance().level;
        var gameTime = level == null ? 0.0f : level.getGameTime() + partialTick;
        var ctx = new FrameContext(
                pos,
                cameraState.pos,
                gameTime,
                partialTick,
                deltaTracker.getGameTimeDeltaTicks(),
                projection,
                new Matrix4f(cameraState.viewRotationMatrix),
                Graphics.getProjectionMatrixBuffer()
        );
        tick(ctx);
        for (var sampler : SAMPLERS) sampler.sample(ctx);
        for (var effect : WORLD_EFFECTS) effect.submit(ctx, poses, output);
    }

    private static void tick(FrameContext ctx) {
        var iterator = TICKING.iterator();
        while (iterator.hasNext()) {
            var effect = iterator.next();
            effect.tick(ctx);
            if (!effect.isAlive()) {
                iterator.remove();
                effect.onRemoved();
            }
        }
    }

    public static void close() {
        for (var effect : TICKING) effect.onRemoved();
        TICKING.clear();
        SAMPLERS.clear();
        WORLD_EFFECTS.clear();
    }
}
