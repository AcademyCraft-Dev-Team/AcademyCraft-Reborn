package org.academy.internal.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.common.ability.data.SkillData;
import org.academy.internal.client.render.effect.FrameContext;
import org.academy.internal.client.render.effect.VfxContexts;
import org.academy.internal.client.time.TemporalEffectHistory;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

public final class AcceleratorAuraVfx {
    private static final RenderType RIBBON = EffectQuad.textured("accelerator_ribbon",
            AcademyCraft.academy("textures/ability/generic/effect/glow_circle.png"));
    private static final float MAX_DISTANCE_SQ = 64 * 64;
    private static final TemporalEffectHistory.Projection<List<EffectQuad>> HISTORY =
            TemporalEffectHistory.Projection.early(8L << 20, 512L << 10);

    private AcceleratorAuraVfx() {
    }

    public static void register() {
        VfxContexts.register(AcceleratorAuraVfx::submit);
    }

    private static void submit(FrameContext ctx, PoseStack poses, SubmitNodeCollector output) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null) return;
        HISTORY.beginFrame();
        var camPos = ctx.cameraPos();
        var ribbons = new ArrayList<EffectQuad>();
        float partial = ctx.partialTick();
        boolean localFirstPerson = mc.options.getCameraType().isFirstPerson();
        var localPlayer = mc.player;
        boolean localKineticActive = localPlayer != null && AbilitySystemClient.getSkillData(Skills.KINETIC_ENERGY_APPLIED.get())
                .map(SkillData::isEnabled)
                .orElse(false);

        for (Player player : level.players()) {
            if (player.isRemoved() || !player.isAlive() || player.isSpectator()) continue;
            boolean isLocal = player == localPlayer;
            boolean abyssActive = Boolean.TRUE.equals(player.getData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get()));
            boolean kineticActive = isLocal && localKineticActive;
            if (!abyssActive && !kineticActive) continue;

            Vec3 sampledPos = TemporalEntityPresentation.samplePosition(player, partial);
            double px = sampledPos.x;
            double py = sampledPos.y;
            double pz = sampledPos.z;
            float time = (float) (TemporalPresentationClock.sampleEntityTicks(player) / 20.0);
            float dx = (float) (px - camPos.x);
            float dy = (float) (py - camPos.y);
            float dz = (float) (pz - camPos.z);
            if (dx * dx + dy * dy + dz * dz > MAX_DISTANCE_SQ) continue;
            var actorSink = new ArrayList<EffectQuad>();
            if (kineticActive) {
                emitKineticFilaments(actorSink, camPos, px, py, pz, player.getBbHeight(), time, localFirstPerson);
            }
            if (abyssActive) {
                emitAbyssRing(actorSink, camPos, px, py, pz, time, isLocal && localFirstPerson);
            }
            if (HISTORY.live(player, sampledPos, 160L * actorSink.size(), null, () -> actorSink))
                ribbons.addAll(actorSink);
        }
        HISTORY.replay(partial, ribbons::addAll);
        EffectQuad.submit(poses, output, camPos, RIBBON, .25f, ribbons);
    }

    private static void emitKineticFilaments(
            List<EffectQuad> sink, Vector3f camPos, double px, double py, double pz, float height, float time, boolean firstPerson
    ) {
        float baseAlpha = firstPerson ? 0.11f : 0.22f;
        float radius = firstPerson ? 0.56f : 0.45f;
        int strands = 2;
        int segments = 8;
        for (int s = 0; s < strands; s++) {
            float baseAngle = time * 2.1f + s * Mth.PI;
            float baseY = (s == 0 ? 0.26f : 0.56f) * height;
            Vector3f prev = null;
            for (int i = 0; i <= segments; i++) {
                float u = i / (float) segments;
                float ang = baseAngle + u * 1.4f;
                float yOff = baseY + u * 0.32f + Mth.sin(time * 2.8f + u * 3.8f) * 0.025f;
                Vector3f curr = new Vector3f(
                        (float) px + Mth.cos(ang) * radius,
                        (float) py + yOff,
                        (float) pz + Mth.sin(ang) * radius
                );
                if (prev != null) {
                    float taper = Mth.sin(u * Mth.PI);
                    var color = new Vector4f(0.86f, 0.93f, 1.0f, baseAlpha * Math.max(0.15f, taper));
                    emitCameraRibbon(sink, camPos, prev, curr, 0.018f, color);
                }
                prev = curr;
            }
        }
    }

    private static void emitAbyssRing(
            List<EffectQuad> sink, Vector3f camPos, double px, double py, double pz, float time, boolean firstPerson
    ) {
        float alphaScale = firstPerson ? 0.35f : 0.70f;
        int segments = 28;
        float outerRadius = 0.92f + Mth.sin(time * 1.8f) * 0.025f;
        float innerRadius = 0.74f;
        float y = (float) py + 0.07f;
        var outerColor = new Vector4f(0.16f, 0.22f, 0.34f, 0.80f * alphaScale);
        var innerColor = new Vector4f(0.76f, 0.91f, 1.0f, 0.54f * alphaScale);

        Vector3f prevOuter = null;
        Vector3f prevInner = null;
        for (int i = 0; i <= segments; i++) {
            float a1 = (i / (float) segments) * Mth.TWO_PI + time * 0.45f;
            float a2 = (i / (float) segments) * Mth.TWO_PI - time * 0.72f;
            Vector3f currOuter = new Vector3f((float) px + Mth.cos(a1) * outerRadius, y, (float) pz + Mth.sin(a1) * outerRadius);
            Vector3f currInner = new Vector3f((float) px + Mth.cos(a2) * innerRadius, y + 0.025f, (float) pz + Mth.sin(a2) * innerRadius);
            if (prevOuter != null) {
                emitCameraRibbon(sink, camPos, prevOuter, currOuter, 0.032f, outerColor);
                emitCameraRibbon(sink, camPos, prevInner, currInner, 0.018f, innerColor);
            }
            prevOuter = currOuter;
            prevInner = currInner;
        }
    }

    private static void emitCameraRibbon(
            List<EffectQuad> sink, Vector3f camPos, Vector3f a, Vector3f b, float halfWidth, Vector4f color
    ) {
        Vector3f seg = new Vector3f(b).sub(a);
        if (seg.lengthSquared() < 1.0e-7f) return;
        Vector3f mid = new Vector3f(a).add(b).mul(0.5f);
        Vector3f view = new Vector3f(camPos).sub(mid);
        Vector3f side = seg.cross(view, new Vector3f());
        if (side.lengthSquared() < 1.0e-7f) side.set(0.0f, 1.0f, 0.0f);
        side.normalize().mul(halfWidth);

        Vector3f c0 = new Vector3f(a).sub(side);
        Vector3f c1 = new Vector3f(b).sub(side);
        Vector3f c2 = new Vector3f(b).add(side);
        Vector3f c3 = new Vector3f(a).add(side);
        sink.add(new EffectQuad(c0, c1, c2, c3, color));
    }

}
