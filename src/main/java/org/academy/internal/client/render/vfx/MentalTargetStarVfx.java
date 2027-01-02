package org.academy.internal.client.render.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.vfx.VfxContexts;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.academy.internal.client.ability.mentalout.MentaloutRosterClientState;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(Dist.CLIENT)
public final class MentalTargetStarVfx {
    private static final Identifier GRAPH = AcademyCraft.academy("vfxgraph/mental_target_star");
    private static final Map<UUID, MentalTargetStarVfx> ACTIVE = new HashMap<>();
    private final LivingEntity living;
    private final ActiveEffect effect;
    private boolean coordinated;
    private MentaloutRosterClientState.@Nullable Entry roster;

    private MentalTargetStarVfx(LivingEntity living) {
        this.living = living;
        effect = VfxGraphManager.INSTANCE.spawnFollow(GRAPH, living);
        effect.setRenderDistance(96);
        effect.bindFrame(this::sample);
    }

    public static void register() {
        VfxContexts.onWorldReset(MentalTargetStarVfx::clear);
    }

    private static void clear() {
        ACTIVE.values().forEach(marker -> marker.effect.stop());
        ACTIVE.clear();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post ignored) {
        var client = Minecraft.getInstance();
        var level = client.level;
        var manager = VfxGraphManager.INSTANCE;
        if (level == null || !manager.isInitialized()) {
            clear();
            return;
        }

        for (var marker : ACTIVE.values()) {
            marker.coordinated = false;
            marker.roster = null;
        }
        int remaining = manager.budget().maxParticlesPerEffect();
        int targetId = coordinatedTarget();
        if (remaining >= 4 && targetId >= 0 && level.getEntity(targetId) instanceof LivingEntity linked && visible(linked)) {
            marker(linked).coordinated = true;
            remaining -= 4;
        }
        for (var entry : MentaloutRosterClientState.snapshot().entries()) {
            if (remaining < 2) break;
            if (!(level.getEntity(entry.entityId()) instanceof LivingEntity living)
                    || !living.getUUID().equals(entry.targetUuid()) || !visible(living)) continue;
            marker(living).roster = entry;
            remaining -= 2;
        }
        ACTIVE.values().removeIf(marker -> {
            if (marker.coordinated || marker.roster != null) return false;
            marker.effect.stop();
            return true;
        });
    }

    private static boolean visible(LivingEntity entity) {
        var client = Minecraft.getInstance();
        return entity.isAlive() && !entity.isRemoved()
                && (entity != client.getCameraEntity() || !client.options.getCameraType().isFirstPerson())
                && entity.distanceToSqr(client.gameRenderer.mainCamera().position()) <= 96 * 96;
    }

    private static MentalTargetStarVfx marker(LivingEntity entity) {
        return ACTIVE.compute(entity.getUUID(), (id, old) -> {
            if (old != null) {
                if (old.living == entity && !old.effect.isStopped()) return old;
                old.effect.stop();
            }
            return new MentalTargetStarVfx(entity);
        });
    }

    private static int coordinatedTarget() {
        var player = Minecraft.getInstance().player;
        return player == null ? -1 : player.getExistingData(AttachmentTypes.COORDINATED_TARGET.get()).orElse(-1);
    }

    private static void placeStar(ParticleBuffer buffer, int base, float x, float y, float z, float size) {
        while (buffer.count() < base + 2) buffer.spawn();
        for (int index = base; index < base + 2; index++) {
            buffer.setPosition(index, x, y, z);
            buffer.setSize(index, size);
            buffer.setLayer(index, ParticleBuffer.layerByte(index == base ? "twin_star" : "stars"));
        }
    }

    private boolean sample(ActiveEffect active, GraphCamera camera, float partialTick) {
        if (!living.isAlive() || living.isRemoved()) return false;
        var buffer = active.effect().buffer();
        int limit = Math.min(VfxGraphManager.INSTANCE.budget().maxParticlesPerEffect(),
                buffer.count() + buffer.remainingSpawns());
        int count = 0;
        if (coordinated && limit >= 4) {
            var radius = living.getBbWidth() * 0.5f + 0.18f;
            var phase = (float) (TemporalPresentationClock.sampleEntityTicks(living) * 0.095);
            for (int side = -1; side <= 1; side += 2) {
                float x = side * radius * Mth.cos(phase);
                float z = side * radius * Mth.sin(phase);
                float y = living.getBbHeight() * 0.72f + side * 0.12f * Mth.sin(phase * 2);
                int base = count++;
                int glow = count++;
                placeStar(buffer, base, x, y, z, 0.19f);
                buffer.setColor(base, 1, 0.95f, 0.64f, 1);
                buffer.setColor(glow, 1, 0.70f, 0.13f, 0.82f);
            }
        }
        var entry = roster;
        if (entry != null && count + 2 <= limit) {
            float time = (float) (TemporalPresentationClock.sampleEntityTicks(living) / 20.0);
            float phase = (entry.entityId() & 31) * 0.45f;
            boolean stupor = entry.hasFlag(MentaloutRosterClientState.FLAG_STUPOR);
            float bob = stupor ? 0 : Mth.sin(time * 2.6f + phase) * 0.045f;
            float height = living.getBbHeight() + 0.44f + bob;
            float pulse = stupor ? 0.94f : 0.94f + 0.08f * Mth.sin(time * 3.4f + phase);
            float size = Mth.clamp(0.24f + living.getBbWidth() * 0.14f, 0.28f, 0.56f) * pulse;
            int base = count++;
            int glow = count++;
            placeStar(buffer, base, 0, height, 0, size);
            if (entry.hasFlag(MentaloutRosterClientState.FLAG_MISIDENTIFICATION)) {
                float alert = 0.85f + 0.15f * Mth.sin(time * 7.0f + phase);
                buffer.setColor(base, 1, 0.72f * alert, 0.24f, 0.96f);
                buffer.setColor(glow, 1, 0.56f, 0.12f, 0.72f * alert);
            } else if (stupor) {
                buffer.setColor(base, 1, 0.92f, 0.56f, 0.90f);
                buffer.setColor(glow, 1, 0.76f, 0.24f, 0.50f);
            } else if (entry.hasFlag(MentaloutRosterClientState.FLAG_IMPRESSION)) {
                buffer.setColor(base, 1, 0.94f, 0.58f, 0.96f);
                buffer.setColor(glow, 1, 0.74f, 0.22f, 0.72f);
            } else {
                buffer.setColor(base, 1, 0.89f, 0.46f, 0.95f);
                buffer.setColor(glow, 1, 0.64f, 0.14f, 0.66f);
            }
        }
        while (buffer.count() > count) buffer.kill(buffer.count() - 1);
        return true;
    }
}
