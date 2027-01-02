package org.academy.api.client.render.vfx;

import java.util.Set;
import java.util.List;
import java.util.LinkedHashSet;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.runtime.VfxCleanup;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.api.distmarker.Dist;
import net.minecraft.client.multiplayer.ClientLevel;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import org.academy.internal.client.render.vfx.SpatialCutFrameProjectionContext;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

@EventBusSubscriber(Dist.CLIENT)
public final class VfxContexts {
    private static final Set<Runnable> WORLD_CLEANUP = new LinkedHashSet<>();

    private VfxContexts() {
    }

    public static void onWorldReset(Runnable cleanup) {
        WORLD_CLEANUP.add(cleanup);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ClientLevel level)) return;
        var current = Minecraft.getInstance().level;
        if (current == null || current == level) resetWorld();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        resetWorld();
    }

    public static void resetWorld() {
        var failures = new VfxCleanup();
        for (var cleanup : List.copyOf(WORLD_CLEANUP)) failures.attempt(cleanup);
        failures.attempt(VfxGraphManager.INSTANCE::clearEffects);
        failures.finish();
    }

    public static void submit(DeltaTracker deltaTracker, CameraRenderState cameraState) {
        var frameProjection = SpatialCutFrameProjectionContext.currentCopy();
        var projection = frameProjection == null
                ? new Matrix4f(cameraState.projectionMatrix) : frameProjection;
        var camera = new VfxCamera(
                new Vector3f((float) cameraState.pos.x, (float) cameraState.pos.y, (float) cameraState.pos.z),
                new Quaternionf(cameraState.orientation),
                projection,
                new Matrix4f(cameraState.viewRotationMatrix),
                fov(projection),
                RenderSystem.getProjectionMatrixBuffer()
        );
        var partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
        var level = Minecraft.getInstance().level;
        var gameTime = level == null ? 0.0f : level.getGameTime() + partialTick;
        VfxManager.INSTANCE.sampleFrame(new VfxFrameContext(
                camera, deltaTracker.getGameTimeDeltaTicks(), gameTime, partialTick, cameraState.pos
        ));
    }

    private static float fov(Matrix4f projection) {
        return (float) (2.0 * (Math.atan(1.0 / projection.m11())) * Mth.RAD_TO_DEG);
    }
}
