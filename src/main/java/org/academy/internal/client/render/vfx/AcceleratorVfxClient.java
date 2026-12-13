package org.academy.internal.client.render.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.common.network.AcceleratorVisualPacket;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * Client-side VFXGraph dispatcher for Accelerator one-shot and soul-separation visual bursts.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class AcceleratorVfxClient {
    private static final int MAX_ACTIVE = 48;
    private static final int MAX_SPAWNS_PER_TICK = 8;
    private static final Identifier GRAPH_KINETIC_LIFT = AcademyCraft.academy("vfxgraph/kinetic_throw_lift");
    private static final Identifier GRAPH_ABYSS_LOCK = AcademyCraft.academy("vfxgraph/crossing_abyss_lock");
    private static final Identifier GRAPH_ABYSS_SEVER = AcademyCraft.academy("vfxgraph/crossing_abyss_sever");

    private static final Deque<ActiveEffect> ACTIVE = new ArrayDeque<>();
    private static final Map<Integer, ActiveEffect> ABYSS_LOCKS = new HashMap<>();
    private static @Nullable ClientLevel trackedLevel;
    private static long lastSpawnTick = Long.MIN_VALUE;
    private static int spawnsThisTick;

    private AcceleratorVfxClient() {
    }

    public static void init() {
        MisakaNetworkClient.NETWORK_MANAGER.register(AcceleratorVfxClient.class);
    }

    @SubscribePacket
    public static void onPacket(AcceleratorVisualPacket packet) {
        var mc = Minecraft.getInstance();
        if (!mc.isSameThread()) {
            mc.execute(() -> onPacket(packet));
            return;
        }
        var level = mc.level;
        if (level != trackedLevel) reset(level);
        if (level == null || !level.dimension().identifier().equals(packet.dimension)) return;

        if (packet.kind == AcceleratorVisualPacket.Kind.VECTOR_ACCEL_BURST) {
            VectorAccelSonicRingVfx.spawnTrail(level, packet.origin, packet.direction, packet.actorEntityId);
            return;
        }

        var pos = new Vector3f((float) packet.origin.x, (float) packet.origin.y, (float) packet.origin.z);
        var graphId = switch (packet.kind) {
            case KINETIC_THROW_LIFT -> GRAPH_KINETIC_LIFT;
            case ABYSS_SEPARATE_LOCK -> GRAPH_ABYSS_LOCK;
            case ABYSS_SEPARATE_FINISH -> GRAPH_ABYSS_SEVER;
            case VECTOR_ACCEL_BURST -> throw new IllegalStateException("Handled above");
        };

        if (packet.kind == AcceleratorVisualPacket.Kind.ABYSS_SEPARATE_FINISH && packet.targetEntityId >= 0) {
            var priorLock = ABYSS_LOCKS.remove(packet.targetEntityId);
            if (priorLock != null) priorLock.stop();
        }

        ACTIVE.removeIf(ActiveEffect::isStopped);
        long now = level.getGameTime();
        if (now != lastSpawnTick) {
            lastSpawnTick = now;
            spawnsThisTick = 0;
        }
        if (spawnsThisTick >= MAX_SPAWNS_PER_TICK
                && packet.kind != AcceleratorVisualPacket.Kind.ABYSS_SEPARATE_FINISH) return;
        spawnsThisTick++;
        if (ACTIVE.size() >= MAX_ACTIVE) {
            var evicted = ACTIVE.pollFirst();
            if (evicted != null) evicted.stop();
        }

        var effect = VfxGraphManager.INSTANCE.spawn(graphId, pos);
        effect.bindReplaySubject(level.getEntity(packet.targetEntityId >= 0 ? packet.targetEntityId : packet.actorEntityId));
        effect.setGameTimeLifetimeSeconds(Math.max(0.35f, packet.durationTicks / 20.0f));
        effect.setRenderDistance(96);
        effect.setCullingSphere(pos, Math.max(4.0f, packet.scale + 2.0f));

        if (packet.kind == AcceleratorVisualPacket.Kind.ABYSS_SEPARATE_LOCK && packet.targetEntityId >= 0) {
            var prev = ABYSS_LOCKS.put(packet.targetEntityId, effect);
            if (prev != null) prev.stop();
            final var boundLevel = level;
            final int targetId = packet.targetEntityId;
            effect.bindFrame((active, camera, partialTick) -> {
                if (Minecraft.getInstance().level != boundLevel) return false;
                var entity = boundLevel.getEntity(targetId);
                if (!(entity instanceof LivingEntity living) || living.isRemoved() || !living.isAlive()) {
                    return false;
                }
                active.bindReplaySubject(living);
                var samplePos = TemporalEntityPresentation.samplePosition(living, partialTick);
                var tracked = new Vector3f(
                        (float) samplePos.x,
                        (float) samplePos.y + living.getBbHeight() * 0.5f,
                        (float) samplePos.z
                );
                active.setPosition(tracked);
                active.setCullingSphere(tracked, 4.5f);
                return true;
            });
        }

        ACTIVE.addLast(effect);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        if (level != trackedLevel) {
            reset(level);
            return;
        }
        ACTIVE.removeIf(ActiveEffect::isStopped);
        ABYSS_LOCKS.values().removeIf(ActiveEffect::isStopped);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset(null);
    }

    private static void reset(@Nullable ClientLevel next) {
        for (var effect : ACTIVE) effect.stop();
        ACTIVE.clear();
        for (var lock : ABYSS_LOCKS.values()) lock.stop();
        ABYSS_LOCKS.clear();
        trackedLevel = next;
    }
}
