package org.academy.internal.client.render.effect;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.vfxgraph.runtime.VfxCleanup;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@EventBusSubscriber(Dist.CLIENT)
public final class VfxContexts {
    private static final Set<TickingVfx> SERVICES = new LinkedHashSet<>();
    private static final Set<Runnable> WORLD_CLEANUP = new LinkedHashSet<>();
    private static final Set<TickingVfx> TICKING = new LinkedHashSet<>();
    private static final Set<FrameSampler> SAMPLERS = new LinkedHashSet<>();
    private static final Set<WorldEffect> WORLD_EFFECTS = new LinkedHashSet<>();

    private VfxContexts() {
    }

    public static void registerService(TickingVfx effect) {
        SERVICES.add(effect);
    }

    public static void onWorldReset(Runnable cleanup) {
        WORLD_CLEANUP.add(cleanup);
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
                RenderSystem.getProjectionMatrixBuffer()
        );
        var ticking = List.copyOf(TICKING);
        var samplers = List.copyOf(SAMPLERS);
        var world = List.copyOf(WORLD_EFFECTS);
        tick(ctx, SERVICES, List.copyOf(SERVICES));
        tick(ctx, TICKING, ticking);
        for (var sampler : samplers) {
            if (!SAMPLERS.contains(sampler)) continue;
            try {
                sampler.sample(ctx);
            } catch (RuntimeException failure) {
                SAMPLERS.remove(sampler);
                AcademyCraft.getLogger().error("VFX frame sampler failed: {}", sampler, failure);
            }
        }
        for (var effect : world) {
            if (!WORLD_EFFECTS.contains(effect)) continue;
            try {
                effect.submit(ctx, poses, output);
            } catch (RuntimeException failure) {
                WORLD_EFFECTS.remove(effect);
                AcademyCraft.getLogger().error("VFX world submission failed: {}", effect, failure);
                break;
            }
        }
    }

    private static void tick(FrameContext ctx, Set<TickingVfx> owners, List<TickingVfx> snapshot) {
        for (var effect : snapshot) {
            if (!owners.contains(effect)) continue;
            try {
                effect.tick(ctx);
                if (effect.isAlive()) continue;
            } catch (RuntimeException failure) {
                AcademyCraft.getLogger().error("VFX tick failed: {}", effect, failure);
            }
            if (!owners.remove(effect)) continue;
            try {
                effect.onRemoved();
            } catch (RuntimeException failure) {
                AcademyCraft.getLogger().error("VFX removal failed: {}", effect, failure);
            }
        }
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
        drain(TICKING, failures);
        for (var cleanup : List.copyOf(WORLD_CLEANUP)) failures.attempt(cleanup);
        failures.attempt(VfxGraphManager.INSTANCE::clearEffects);
        failures.finish();
    }

    private static void drain(Set<TickingVfx> owners, VfxCleanup failures) {
        var removed = List.copyOf(owners);
        owners.clear();
        for (var effect : removed) failures.attempt(effect::onRemoved);
    }

    public static void close() {
        var failures = new VfxCleanup();
        SAMPLERS.clear();
        WORLD_EFFECTS.clear();
        var cleanups = List.copyOf(WORLD_CLEANUP);
        WORLD_CLEANUP.clear();
        drain(TICKING, failures);
        drain(SERVICES, failures);
        for (var cleanup : cleanups) failures.attempt(cleanup);
        failures.finish();
    }

    @FunctionalInterface
    public interface WorldEffect {
        void submit(FrameContext context, PoseStack poses, SubmitNodeCollector output);
    }
}
