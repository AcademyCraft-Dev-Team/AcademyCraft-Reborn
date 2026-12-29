package org.academy.internal.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.post.GlowEffect;
import org.academy.internal.client.render.effect.FrameContext;
import org.academy.internal.client.render.effect.VfxContexts;
import org.academy.internal.client.time.TemporalEffectHistory;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.common.network.TemporalVisualFields;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;

public final class VectorAccelSonicRingVfx {
    private static final RenderType BASE = EffectQuad.textured("sonic_ring",
            AcademyCraft.academy("textures/ability/accelerator/effect/sonic_boom_ring.png"));
    private static final RenderType GLOW = Render.registerOutputTarget(EffectQuad.textured("sonic_ring_glow",
            AcademyCraft.academy("textures/ability/accelerator/effect/sonic_boom_ring.png")), GlowEffect::glowTarget);
    private static final TemporalEffectHistory.Projection<EffectQuad> HISTORY =
            TemporalEffectHistory.Projection.early(2L << 20, 128L << 10);
    private static final int MAX_ACTIVE_RINGS = 36;
    private static final Deque<RingInstance> RINGS = new ArrayDeque<>();

    private VectorAccelSonicRingVfx() {
    }

    public static void register() {
        VfxContexts.register(VectorAccelSonicRingVfx::submit);
    }

    static void clear() {
        RINGS.clear();
        HISTORY.clear();
    }

    public static void spawnTrail(ClientLevel level, Vec3 centerOrigin, Vec3 flightDirection) {
        spawnTrail(level, centerOrigin, flightDirection, -1);
    }

    static void spawnTrail(@Nullable ClientLevel level, @Nullable Vec3 centerOrigin, @Nullable Vec3 flightDirection, int actorId) {
        if (level == null || centerOrigin == null || flightDirection == null) return;
        double lenSq = flightDirection.lengthSqr();
        if (!Double.isFinite(lenSq) || lenSq < 1.0e-8) return;
        Vec3 forward = flightDirection.normalize();
        Vector3f normal = new Vector3f((float) forward.x, (float) forward.y, (float) forward.z);

        Vector3f ref = Math.abs(normal.y) < 0.92f ? new Vector3f(0.0f, 1.0f, 0.0f) : new Vector3f(1.0f, 0.0f, 0.0f);
        Vector3f u = normal.cross(ref, new Vector3f()).normalize();
        Vector3f v = normal.cross(u, new Vector3f()).normalize();

        long nowNanos = TemporalPresentationClock.frameNanos();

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
    }

    private static void submit(FrameContext ctx, PoseStack poses, SubmitNodeCollector output) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null) return;
        var quads = new ArrayList<EffectQuad>();
        HISTORY.beginFrame();
        long nowNanos = TemporalPresentationClock.frameNanos();
        boolean paused = mc.isPaused();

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


                float t = Math.clamp(localAge / ring.durationTicks, 0.0f, 1.0f);

                float expand = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
                float radius = Mth.lerp(expand, ring.startRadius, ring.endRadius);
                float alpha = (t < 0.12f ? (t / 0.12f) : (1.0f - (t - 0.12f) / 0.88f));
                alpha = Math.clamp(alpha * alpha, 0.0f, 1.0f);
                if (alpha <= 0.008f) continue;

                Vector3f center = new Vector3f((float) ring.center.x, (float) ring.center.y, (float) ring.center.z);
                Vector3f ru = new Vector3f(ring.u).mul(radius);
                Vector3f rv = new Vector3f(ring.v).mul(radius);
                Vector3f c0 = new Vector3f(center).sub(ru).sub(rv);
                Vector3f c1 = new Vector3f(center).add(ru).sub(rv);
                Vector3f c2 = new Vector3f(center).add(ru).add(rv);
                Vector3f c3 = new Vector3f(center).sub(ru).add(rv);

                var baseColor = new Vector4f(0.90f, 0.96f, 1.0f, alpha * 0.92f);
                var quad = new EffectQuad(c0, c1, c2, c3, baseColor);
                if (HISTORY.live(level.getEntity(ring.actorId), ring.center, 160, null, () -> quad)) quads.add(quad);
            }
        }
        HISTORY.replay(ctx.partialTick(), quads::add);
        if (quads.isEmpty()) return;
        EffectQuad.submit(poses, output, ctx.cameraPos(), BASE, 0, quads);
        var glow = quads.stream().map(q -> new EffectQuad(q.a(), q.b(), q.c(), q.d(),
                new Vector4f(.68f, .88f, 1, q.color().w * .45f / .92f))).toList();
        EffectQuad.submit(poses, output, ctx.cameraPos(), GLOW, 0, glow);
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

}
