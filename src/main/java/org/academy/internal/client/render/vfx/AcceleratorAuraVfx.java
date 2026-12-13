package org.academy.internal.client.render.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.render.vfx.Vfx;
import org.academy.api.client.render.vfx.VfxFrameContext;
import org.academy.api.client.render.vfx.VfxManager;
import org.academy.api.client.render.vfx.VfxPhase;
import org.academy.api.client.render.vfx.VfxRegistry;
import org.academy.api.client.render.vfx.VfxSink;
import org.academy.internal.client.time.TemporalEffectHistory;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.skilldata.SkillData;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

/**
 * Restrained Accelerator sustained aura rendering:
 * - Kinetic Energy Applied: deliberately austere, whisper-thin pale-white air filaments around the body.
 * - Crossing the Abyss: cold dark-silver/ice-white abyssal ring close to the ground.
 * Vector Deviation intentionally keeps its existing spatial distortion ring with no extra ornament.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class AcceleratorAuraVfx implements Vfx {
    private static final Identifier SOFT_TEX = AcademyCraft.academy("textures/ability/generic/effect/glow_circle.png");
    private static final Vector2f UV0 = new Vector2f(0.25f, 0.75f);
    private static final Vector2f UV1 = new Vector2f(0.75f, 0.75f);
    private static final Vector2f UV2 = new Vector2f(0.75f, 0.25f);
    private static final Vector2f UV3 = new Vector2f(0.25f, 0.25f);
    private static final float MAX_DISTANCE_SQ = 64.0f * 64.0f;

    private static @Nullable AcceleratorAuraVfx activeInstance;
    private final ClientLevel level;

    private AcceleratorAuraVfx(ClientLevel level) {
        this.level = level;
    }

    public static void register() {
        VfxRegistry.register(RibbonQuad.class, VfxPhase.WORLD_TRANSLUCENT, new TexturedQuadRenderer(false));
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            activeInstance = null;
            return;
        }
        if (activeInstance == null || activeInstance.level != level || !activeInstance.isAlive()) {
            activeInstance = new AcceleratorAuraVfx(level);
            VfxManager.INSTANCE.spawn(activeInstance);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        activeInstance = null;
    }

    @Override
    public void sample(VfxFrameContext ctx, VfxSink sink) {
        var mc = Minecraft.getInstance();
        if (mc.level != level) return;
        var camera = ctx.camera();
        var camPos = camera.pos();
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
            if (!VfxVisibility.sphere(camera, new Vec3(px, py + 1.0, pz), 2.5f)) continue;
            var actorSink = TemporalEffectHistory.sink(sink, player, sampledPos);
            if (actorSink == null) continue;

            if (kineticActive) {
                emitKineticFilaments(actorSink, camPos, px, py, pz, player.getBbHeight(), time, isLocal && localFirstPerson);
            }
            if (abyssActive) {
                emitAbyssRing(actorSink, camPos, px, py, pz, time, isLocal && localFirstPerson);
            }
        }
    }

    /** Ultra-restrained pale air filaments for Kinetic Energy Applied. */
    private static void emitKineticFilaments(
            VfxSink sink, Vector3f camPos, double px, double py, double pz, float height, float time, boolean firstPerson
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

    /** Cold dark-silver & ice-cyan abyssal ring close to the ground for Crossing the Abyss. */
    private static void emitAbyssRing(
            VfxSink sink, Vector3f camPos, double px, double py, double pz, float time, boolean firstPerson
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
            VfxSink sink, Vector3f camPos, Vector3f a, Vector3f b, float halfWidth, Vector4f color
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
        sink.push(new RibbonQuad(SOFT_TEX, c0, c1, c2, c3, color));
    }

    @Override
    public boolean isAlive() {
        return Minecraft.getInstance().level == level && activeInstance == this;
    }

    private record RibbonQuad(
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
