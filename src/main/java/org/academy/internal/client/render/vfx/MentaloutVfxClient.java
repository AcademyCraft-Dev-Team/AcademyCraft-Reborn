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
import org.academy.internal.common.network.MentaloutVisualPacket;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Client-side VFXGraph dispatcher for Mental Out one-shot visual bursts (orange and bright gold theme).
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class MentaloutVfxClient {
    private static final int MAX_ACTIVE = 48;
    private static final int MAX_SPAWNS_PER_TICK = 8;
    private static final Identifier GRAPH_REMOTE_PULSE = AcademyCraft.academy("vfxgraph/mental_remote_pulse");
    private static final Identifier GRAPH_COMMAND_PING = AcademyCraft.academy("vfxgraph/mental_command_ping");
    private static final Identifier GRAPH_PAIN_SUPPRESSION = AcademyCraft.academy("vfxgraph/mental_pain_suppression");
    private static final Identifier GRAPH_MIND_DESTRUCTION = AcademyCraft.academy("vfxgraph/mental_mind_destruction");

    private static final Deque<ActiveEffect> ACTIVE = new ArrayDeque<>();
    private static @Nullable ClientLevel trackedLevel;
    private static long lastSpawnTick = Long.MIN_VALUE;
    private static int spawnsThisTick;

    private MentaloutVfxClient() {
    }

    public static void init() {
        MisakaNetworkClient.NETWORK_MANAGER.register(MentaloutVfxClient.class);
    }

    @SubscribePacket
    public static void onPacket(MentaloutVisualPacket packet) {
        var mc = Minecraft.getInstance();
        if (!mc.isSameThread()) {
            mc.execute(() -> onPacket(packet));
            return;
        }
        var level = mc.level;
        if (level != trackedLevel) reset(level);
        if (level == null || !packet.active() || !level.dimension().identifier().equals(packet.dimension())) return;

        var graphId = switch (packet.kind()) {
            case REMOTE_PULSE -> GRAPH_REMOTE_PULSE;
            case COMMAND_PING -> GRAPH_COMMAND_PING;
            case PAIN_BLOCK -> GRAPH_PAIN_SUPPRESSION;
            case MIND_DESTRUCTION, STAR_SHATTER -> GRAPH_MIND_DESTRUCTION;
        };

        var pos = new Vector3f((float) packet.position().x, (float) packet.position().y, (float) packet.position().z);
        int followId = switch (packet.kind()) {
            case PAIN_BLOCK -> packet.actorEntityId();
            case MIND_DESTRUCTION, STAR_SHATTER -> packet.targetEntityId();
            default -> -1;
        };
        float yOffset = packet.kind() == MentaloutVisualPacket.Kind.STAR_SHATTER ? 0.38f : 0.0f;

        ACTIVE.removeIf(ActiveEffect::isStopped);
        long now = level.getGameTime();
        if (now != lastSpawnTick) {
            lastSpawnTick = now;
            spawnsThisTick = 0;
        }
        if (spawnsThisTick >= MAX_SPAWNS_PER_TICK) return;
        spawnsThisTick++;
        if (ACTIVE.size() >= MAX_ACTIVE) {
            var evicted = ACTIVE.pollFirst();
            if (evicted != null) evicted.stop();
        }
        var effect = VfxGraphManager.INSTANCE.spawn(graphId, pos);
        effect.bindReplaySubject(level.getEntity(followId >= 0 ? followId : packet.actorEntityId()));
        effect.setGameTimeLifetimeSeconds(Math.max(0.35f, packet.durationTicks() / 20.0f));
        effect.setRenderDistance(96);
        effect.setCullingSphere(pos, 4.0f);
        if (followId >= 0) {
            final var boundLevel = level;
            effect.bindFrame((active, camera, partialTick) -> {
                if (Minecraft.getInstance().level != boundLevel) return false;
                var entity = boundLevel.getEntity(followId);
                if (entity instanceof LivingEntity living && !living.isRemoved()) {
                    active.bindReplaySubject(living);
                    float ex = (float) Mth.lerp(partialTick, living.xo, living.getX());
                    float ey = (float) Mth.lerp(partialTick, living.yo, living.getY())
                            + (yOffset > 0 ? living.getBbHeight() + yOffset : living.getBbHeight() * 0.65f);
                    float ez = (float) Mth.lerp(partialTick, living.zo, living.getZ());
                    var tracked = new Vector3f(ex, ey, ez);
                    active.setPosition(tracked);
                    active.setCullingSphere(tracked, 4.0f);
                }
                return true;
            });
        }
        ACTIVE.addLast(effect);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post ignored) {
        var level = Minecraft.getInstance().level;
        if (level != trackedLevel) {
            reset(level);
            return;
        }
        ACTIVE.removeIf(ActiveEffect::isStopped);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut ignored) {
        reset(null);
    }

    private static void reset(@Nullable ClientLevel next) {
        for (var effect : ACTIVE) effect.stop();
        ACTIVE.clear();
        trackedLevel = next;
    }
}
