package org.academy.internal.client.render.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.vfx.Vfx;
import org.academy.api.client.render.vfx.VfxFrameContext;
import org.academy.api.client.render.vfx.VfxManager;
import org.academy.api.client.render.vfx.VfxPhase;
import org.academy.api.client.render.vfx.VfxRegistry;
import org.academy.api.client.render.vfx.VfxSink;
import org.academy.internal.client.time.TemporalEffectHistory;
import org.academy.api.client.resources.R;
import org.academy.internal.client.ability.mentalout.MentaloutRosterClientState;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

/**
 * Renders Shokuhou Misaki's twin golden four-point stars (one large, one small)
 * hovering above every Mental Out controlled target in the client's synchronized roster.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class MentalTargetStarVfx implements Vfx {
    private static final Vector2f UV0 = new Vector2f(0.0f, 1.0f);
    private static final Vector2f UV1 = new Vector2f(1.0f, 1.0f);
    private static final Vector2f UV2 = new Vector2f(1.0f, 0.0f);
    private static final Vector2f UV3 = new Vector2f(0.0f, 0.0f);
    private static final float MAX_RENDER_DISTANCE_SQ = 96.0f * 96.0f;

    private static @Nullable MentalTargetStarVfx activeInstance;
    private final ClientLevel level;

    private MentalTargetStarVfx(ClientLevel level) {
        this.level = level;
    }

    public static void register() {
        VfxRegistry.register(BaseQuad.class, VfxPhase.WORLD_TRANSLUCENT, new TexturedQuadRenderer(false));
        VfxRegistry.register(GlowQuad.class, VfxPhase.WORLD_GLOW, new TexturedQuadRenderer(true));
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post ignored) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            activeInstance = null;
            return;
        }
        if (activeInstance == null || activeInstance.level != level || !activeInstance.isAlive()) {
            activeInstance = new MentalTargetStarVfx(level);
            VfxManager.INSTANCE.spawn(activeInstance);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut ignored) {
        activeInstance = null;
    }

    @Override
    public void sample(VfxFrameContext ctx, VfxSink sink) {
        if (Minecraft.getInstance().level != level) return;
        var entries = MentaloutRosterClientState.snapshot().entries();
        if (entries.isEmpty()) return;

        var camera = ctx.camera();
        var camPos = camera.pos();
        var right = new Vector3f(1.0f, 0.0f, 0.0f).rotate(camera.orientation());
        var up = new Vector3f(0.0f, 1.0f, 0.0f).rotate(camera.orientation());
        float partial = ctx.partialTick();
        var camEntity = Minecraft.getInstance().getCameraEntity();

        for (var entry : entries) {
            var entity = level.getEntity(entry.entityId());
            if (!(entity instanceof LivingEntity living) || living.isRemoved() || !living.isAlive()) continue;
            if (!living.getUUID().equals(entry.targetUuid())) continue;
            // Avoid blocking first-person view when intruding/controlling this exact entity.
            if (living == camEntity && Minecraft.getInstance().options.getCameraType().isFirstPerson()) continue;

            Vec3 sampledPos = TemporalEntityPresentation.samplePosition(living, partial);
            var targetSink = TemporalEffectHistory.sink(sink, living, sampledPos);
            if (targetSink == null) continue;
            double ex = sampledPos.x;
            double ey = sampledPos.y;
            double ez = sampledPos.z;
            float time = (float) (TemporalPresentationClock.sampleEntityTicks(living) / 20.0);
            boolean stupor = entry.hasFlag(MentaloutRosterClientState.FLAG_STUPOR);
            boolean misid = entry.hasFlag(MentaloutRosterClientState.FLAG_MISIDENTIFICATION);
            boolean impression = entry.hasFlag(MentaloutRosterClientState.FLAG_IMPRESSION);

            float phase = (entry.entityId() & 31) * 0.45f;
            float bob = stupor ? 0.0f : Mth.sin(time * 2.6f + phase) * 0.045f;
            double headY = ey + living.getBbHeight() + 0.44 + bob;

            float dx = (float) (ex - camPos.x);
            float dy = (float) (headY - camPos.y);
            float dz = (float) (ez - camPos.z);
            float distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > MAX_RENDER_DISTANCE_SQ) continue;
            if (!VfxVisibility.sphere(camera, new Vec3(ex, headY, ez), 0.9f)) continue;

            float pulse = stupor ? 0.94f : 0.94f + 0.08f * Mth.sin(time * 3.4f + phase);
            float halfSize = Mth.clamp(0.24f + living.getBbWidth() * 0.14f, 0.28f, 0.56f) * pulse;

            // Shokuhou Misaki signature palette: vivid orange & bright gold with subtle state tinting.
            Vector4f baseColor;
            Vector4f glowColor;
            if (misid) {
                float alert = 0.85f + 0.15f * Mth.sin(time * 7.0f + phase);
                baseColor = new Vector4f(1.0f, 0.72f * alert, 0.24f, 0.96f);
                glowColor = new Vector4f(1.0f, 0.56f, 0.12f, 0.72f * alert);
            } else if (stupor) {
                baseColor = new Vector4f(1.0f, 0.92f, 0.56f, 0.90f);
                glowColor = new Vector4f(1.0f, 0.76f, 0.24f, 0.50f);
            } else if (impression) {
                baseColor = new Vector4f(1.0f, 0.94f, 0.58f, 0.96f);
                glowColor = new Vector4f(1.0f, 0.74f, 0.22f, 0.72f);
            } else {
                baseColor = new Vector4f(1.0f, 0.89f, 0.46f, 0.95f);
                glowColor = new Vector4f(1.0f, 0.64f, 0.14f, 0.66f);
            }

            Vector3f center = new Vector3f((float) ex, (float) headY, (float) ez);
            Vector3f rx = new Vector3f(right).mul(halfSize);
            Vector3f ry = new Vector3f(up).mul(halfSize);
            Vector3f c0 = new Vector3f(center).sub(rx).sub(ry);
            Vector3f c1 = new Vector3f(center).add(rx).sub(ry);
            Vector3f c2 = new Vector3f(center).add(rx).add(ry);
            Vector3f c3 = new Vector3f(center).sub(rx).add(ry);

            var texture = R.textures.ability.mentalout.mental_star_twin;
            targetSink.push(new BaseQuad(texture, c0, c1, c2, c3, baseColor));
            targetSink.push(new GlowQuad(texture, c0, c1, c2, c3, glowColor));
        }
    }

    @Override
    public boolean isAlive() {
        return Minecraft.getInstance().level == level && activeInstance == this;
    }

    private record BaseQuad(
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

    private record GlowQuad(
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
