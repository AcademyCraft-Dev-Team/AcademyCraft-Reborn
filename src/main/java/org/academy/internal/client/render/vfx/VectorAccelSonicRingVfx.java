package org.academy.internal.client.render.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.vfx.Vfx;
import org.academy.api.client.render.vfx.VfxFrameContext;
import org.academy.api.client.render.vfx.VfxManager;
import org.academy.api.client.render.vfx.VfxPhase;
import org.academy.api.client.render.vfx.VfxRegistry;
import org.academy.api.client.render.vfx.VfxSink;
import org.academy.internal.client.time.TemporalEffectHistory;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.common.network.TemporalVisualFields;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Renders crisp hollow Mach sonic boom rings centered along the Vector Acceleration flight path,
 * strictly perpendicular to the flight direction, synchronized with TemporalPresentationClock.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class VectorAccelSonicRingVfx implements Vfx {
    private static final Identifier RING_TEX = AcademyCraft.academy("textures/ability/accelerator/effect/sonic_boom_ring.png");
    private static final Vector2f UV0 = new Vector2f(0.0f, 1.0f);
    private static final Vector2f UV1 = new Vector2f(1.0f, 1.0f);
    private static final Vector2f UV2 = new Vector2f(1.0f, 0.0f);
    private static final Vector2f UV3 = new Vector2f(0.0f, 0.0f);
    private static final int MAX_ACTIVE_RINGS = 36;

    private static final Deque<RingInstance> RINGS = new ArrayDeque<>();
    private static @Nullable VectorAccelSonicRingVfx activeInstance;
    private final ClientLevel level;

    private VectorAccelSonicRingVfx(ClientLevel level) {
        this.level = level;
    }

    public static void register() {
        VfxRegistry.register(RingBaseQuad.class, VfxPhase.WORLD_TRANSLUCENT, new TexturedQuadRenderer(false));
        VfxRegistry.register(RingGlowQuad.class, VfxPhase.WORLD_GLOW, new TexturedQuadRenderer(true));
    }

    /** Spawns three sequential hollow sonic boom rings perpendicular to the flight trajectory. */
    public static void spawnTrail(ClientLevel level, Vec3 centerOrigin, Vec3 flightDirection) {
        spawnTrail(level, centerOrigin, flightDirection, -1);
    }

    static void spawnTrail(@Nullable ClientLevel level, @Nullable Vec3 centerOrigin, @Nullable Vec3 flightDirection, int actorId) {
        if (level == null || centerOrigin == null || flightDirection == null) return;
        double lenSq = flightDirection.lengthSqr();
        if (!Double.isFinite(lenSq) || lenSq < 1.0e-8) return;
        Vec3 forward = flightDirection.normalize();
        Vector3f normal = new Vector3f((float) forward.x, (float) forward.y, (float) forward.z);

        // Build orthonormal basis (u, v) strictly perpendicular to the flight direction.
        Vector3f ref = Math.abs(normal.y) < 0.92f ? new Vector3f(0.0f, 1.0f, 0.0f) : new Vector3f(1.0f, 0.0f, 0.0f);
        Vector3f u = normal.cross(ref, new Vector3f()).normalize();
        Vector3f v = normal.cross(u, new Vector3f()).normalize();

        long nowNanos = TemporalPresentationClock.frameNanos();
        // 3 crisp hollow rings placed along the central axis of flight
        float[] offsets = {0.45f, 2.55f, 4.85f};
        float[] delaysTicks = {0.0f, 0.85f, 1.85f};
        float[] startRadii = {0.42f, 0.36f, 0.30f};
        float[] endRadii = {2.15f, 1.82f, 1.48f};
        float[] durationsTicks = {7.0f, 7.5f, 8.0f};

        synchronized (RINGS) {
            for (int i = 0; i < offsets.length; i++) {
                while (RINGS.size() >= MAX_ACTIVE_RINGS) RINGS.pollFirst();
                Vec3 pos = centerOrigin.add(forward.scale(offsets[i]));
                RINGS.addLast(new RingInstance(
                        level,
                        actorId,
                        pos,
                        new Vector3f(u),
                        new Vector3f(v),
                        delaysTicks[i],
                        durationsTicks[i],
                        startRadii[i],
                        endRadii[i],
                        nowNanos
                ));
            }
        }
        ensureActive(level);
    }

    private static void ensureActive(ClientLevel level) {
        if (activeInstance == null || activeInstance.level != level || !activeInstance.isAlive()) {
            synchronized (RINGS) {
                RINGS.removeIf(r -> r.level != level);
            }
            activeInstance = new VectorAccelSonicRingVfx(level);
            VfxManager.INSTANCE.spawn(activeInstance);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post ignored) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            clear();
            return;
        }
        ensureActive(level);
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel unloaded) {
            synchronized (RINGS) {
                RINGS.removeIf(r -> r.level == unloaded);
            }
            if (activeInstance != null && activeInstance.level == unloaded) {
                activeInstance = null;
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut ignored) {
        clear();
    }

    private static void clear() {
        synchronized (RINGS) {
            RINGS.clear();
        }
        activeInstance = null;
    }

    @Override
    public void sample(VfxFrameContext ctx, VfxSink sink) {
        var mc = Minecraft.getInstance();
        if (mc.level != level) return;
        long nowNanos = TemporalPresentationClock.frameNanos();
        boolean paused = mc.isPaused();
        var camera = ctx.camera();

        synchronized (RINGS) {
            var it = RINGS.iterator();
            while (it.hasNext()) {
                var ring = it.next();
                if (ring.level != level) {
                    it.remove();
                    continue;
                }
                double realDt = TemporalPresentationClock.sampleRealDeltaSeconds(ring.lastNanos, nowNanos, paused);
                ring.lastNanos = nowNanos;
                ring.ageTicks += TemporalPresentationClock.spatialDeltaTicks(
                        level,
                        TemporalVisualFields.PARTICLE,
                        ring.center.x,
                        ring.center.y,
                        ring.center.z,
                        realDt
                );
                float localAge = (float) ring.ageTicks - ring.delayTicks;
                if (localAge > ring.durationTicks) {
                    it.remove();
                    continue;
                }
                if (localAge < 0.0f) continue;
                if (!VfxVisibility.sphere(camera, ring.center, ring.endRadius + 0.5f)) continue;
                var ringSink = TemporalEffectHistory.sink(sink, level.getEntity(ring.actorId), ring.center);
                if (ringSink == null) continue;

                float t = Mth.clamp(localAge / ring.durationTicks, 0.0f, 1.0f);
                // Fast shockwave expansion (ease-out cubic) + crisp fade out
                float expand = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
                float radius = Mth.lerp(expand, ring.startRadius, ring.endRadius);
                float alpha = (t < 0.12f ? (t / 0.12f) : (1.0f - (t - 0.12f) / 0.88f));
                alpha = Mth.clamp(alpha * alpha, 0.0f, 1.0f);
                if (alpha <= 0.008f) continue;

                Vector3f center = new Vector3f((float) ring.center.x, (float) ring.center.y, (float) ring.center.z);
                Vector3f ru = new Vector3f(ring.u).mul(radius);
                Vector3f rv = new Vector3f(ring.v).mul(radius);
                Vector3f c0 = new Vector3f(center).sub(ru).sub(rv);
                Vector3f c1 = new Vector3f(center).add(ru).sub(rv);
                Vector3f c2 = new Vector3f(center).add(ru).add(rv);
                Vector3f c3 = new Vector3f(center).sub(ru).add(rv);

                var baseColor = new Vector4f(0.90f, 0.96f, 1.0f, alpha * 0.92f);
                var glowColor = new Vector4f(0.68f, 0.88f, 1.0f, alpha * 0.45f);

                // Quad pipelines already disable backface culling; submit once per pass to avoid double-blending.
                ringSink.push(new RingBaseQuad(RING_TEX, c0, c1, c2, c3, baseColor));
                ringSink.push(new RingGlowQuad(RING_TEX, c0, c1, c2, c3, glowColor));
            }
        }
    }

    @Override
    public boolean isAlive() {
        return Minecraft.getInstance().level == level && activeInstance == this;
    }

    private static final class RingInstance {
        final ClientLevel level;
        final int actorId;
        final Vec3 center;
        final Vector3f u;
        final Vector3f v;
        final float delayTicks;
        final float durationTicks;
        final float startRadius;
        final float endRadius;
        double ageTicks;
        long lastNanos;

        RingInstance(
                ClientLevel level,
                int actorId,
                Vec3 center,
                Vector3f u,
                Vector3f v,
                float delayTicks,
                float durationTicks,
                float startRadius,
                float endRadius,
                long startedNanos
        ) {
            this.level = level;
            this.actorId = actorId;
            this.center = center;
            this.u = u;
            this.v = v;
            this.delayTicks = delayTicks;
            this.durationTicks = durationTicks;
            this.startRadius = startRadius;
            this.endRadius = endRadius;
            this.lastNanos = startedNanos;
        }
    }

    private record RingBaseQuad(
            Identifier texture,
            Vector3f corner0,
            Vector3f corner1,
            Vector3f corner2,
            Vector3f corner3,
            Vector4f color
    ) implements WorldQuadData {
        @Override public Vector2f uv0() { return UV0; }
        @Override public Vector2f uv1() { return UV1; }
        @Override public Vector2f uv2() { return UV2; }
        @Override public Vector2f uv3() { return UV3; }
    }

    private record RingGlowQuad(
            Identifier texture,
            Vector3f corner0,
            Vector3f corner1,
            Vector3f corner2,
            Vector3f corner3,
            Vector4f color
    ) implements WorldQuadData {
        @Override public Vector2f uv0() { return UV0; }
        @Override public Vector2f uv1() { return UV1; }
        @Override public Vector2f uv2() { return UV2; }
        @Override public Vector2f uv3() { return UV3; }
    }
}
