package org.academy.internal.client.render.entitycut;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.entitycut.EntityVisualSnapshots;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(Dist.CLIENT)
public final class FrozenExecutionClient {
    private static final int MAX_ACTIVE = 64;
    private static final Map<UUID, ExecutionEffect> ACTIVE = new LinkedHashMap<>();
    private static @Nullable ClientLevel scene;
    private static long renderedFrames;

    private FrozenExecutionClient() {
    }

    public static void prepare(UUID executionId, UUID targetId, int entityId, int durationTicks) {
        updateScene();
        if (scene == null) return;
        var effect = new ExecutionEffect(targetId, entityId, scene.getGameTime(), Math.max(1, durationTicks));
        ACTIVE.put(executionId, effect);
        while (ACTIVE.size() > MAX_ACTIVE) ACTIVE.remove(ACTIVE.keySet().iterator().next());
        capture(scene, effect);
    }

    public static void stop(UUID executionId) {
        ACTIVE.remove(executionId);
    }

    public static Vec3 displacement(UUID executionId) {
        var effect = ACTIVE.get(executionId);
        return effect == null || scene == null ? Vec3.ZERO : displacement(effect, scene.getGameTime(), 0);
    }

    private static Vec3 displacement(ExecutionEffect effect, long now, float partialTick) {
        double progress = Math.clamp((now - effect.started + partialTick) / Math.min(8.0, effect.duration), 0, 1);
        double eased = progress * progress * (3 - 2 * progress);
        return effect.separation.scale(eased);
    }

    public static boolean hasFrozenModel(UUID executionId) {
        var effect = ACTIVE.get(executionId);
        return effect != null && effect.visual != null && effect.visual.ready();
    }

    public static boolean hasFrozenVisual(UUID targetId) {
        return ACTIVE.values().stream().anyMatch(effect -> effect.targetId.equals(targetId)
                && effect.visual != null && !effect.visual.failed());
    }

    public static int frozenTriangles(UUID executionId) {
        var effect = ACTIVE.get(executionId);
        return effect == null || effect.visual == null ? 0 : effect.visual.snapshot().mesh().triangles().size();
    }

    public static long renderedFrames() {
        return renderedFrames;
    }

    private static void capture(ClientLevel level, ExecutionEffect effect) {
        var entity = level.getEntity(effect.entityId);
        if (!(entity instanceof LivingEntity living) || !effect.targetId.equals(entity.getUUID())) return;
        EntityVisualSnapshots.capture(living, 1).ifPresent(snapshot -> {
            try {
                effect.visual = new FrozenEntityVisual(snapshot);
                double yaw = Math.toRadians(living.getYRot());
                double distance = Math.clamp(living.getBbWidth() * 1.1 + .65, .9, 2.4);
                effect.separation = new Vec3(Math.cos(yaw) * distance, Math.clamp(living.getBbHeight() * .18, .2, .5), Math.sin(yaw) * distance);
            } catch (IllegalArgumentException failure) {
                AcademyCraft.LOGGER.debug("Frozen execution model unavailable", failure);
            }
        });
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        updateScene();
        var level = scene;
        if (level == null || Minecraft.getInstance().isPaused()) return;
        ACTIVE.values().removeIf(effect -> level.getGameTime() - effect.started >= effect.duration);
        for (var effect : ACTIVE.values()) if (effect.visual == null) capture(level, effect);
    }

    @SubscribeEvent
    public static void render(LevelRenderEvent event) {
        updateScene();
        if (scene == null) return;
        for (var effect : ACTIVE.values()) {
            if (effect.visual == null) continue;
            float progress = Math.clamp((scene.getGameTime() - effect.started + event.getPartialTick()) / effect.duration, 0, 1);
            effect.visual.render(event, true, progress, displacement(effect, scene.getGameTime(), event.getPartialTick()));
            renderedFrames++;
        }
    }

    private static void updateScene() {
        var level = Minecraft.getInstance().level;
        if (level != scene) {
            ACTIVE.clear();
            scene = level;
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut ignored) {
        ACTIVE.clear();
        scene = null;
    }

    @SubscribeEvent
    public static void playerCloned(ClientPlayerNetworkEvent.Clone event) {
        ACTIVE.values().removeIf(effect -> effect.targetId.equals(event.getNewPlayer().getUUID()));
    }

    @SubscribeEvent
    public static void playerJoined(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ClientLevel && event.getEntity() instanceof Player player && player.isAlive()) {
            ACTIVE.values().removeIf(effect -> effect.targetId.equals(player.getUUID()));
        }
    }

    private static final class ExecutionEffect {
        final UUID targetId;
        final int entityId;
        final long started;
        final int duration;
        @Nullable FrozenEntityVisual visual;
        Vec3 separation = Vec3.ZERO;

        ExecutionEffect(UUID targetId, int entityId, long started, int duration) {
            this.targetId = targetId;
            this.entityId = entityId;
            this.started = started;
            this.duration = duration;
        }
    }
}
