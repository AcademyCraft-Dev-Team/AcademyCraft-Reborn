package org.academy.internal.client.render.vfx;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.internal.common.world.entity.misaka.RelaySatelliteEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

@EventBusSubscriber(Dist.CLIENT)
public final class RelaySatelliteTrailVfxClient {
    private static final ResourceLocation FIRE = AcademyCraft.academy("vfxgraph/demo_fire");
    private static final ResourceLocation ENGINE_SMOKE = AcademyCraft.academy("vfxgraph/entity_smoke");
    private static final ResourceLocation MIST_STREAM = AcademyCraft.academy("vfxgraph/aeromanip_mist_stream");
    private static final ResourceLocation MIST_BURST = AcademyCraft.academy("vfxgraph/aeromanip_mist_burst");
    private static final ResourceLocation MIST_RING = AcademyCraft.academy("vfxgraph/aeromanip_mist_ring");
    private static final ResourceLocation MIST_VORTEX = AcademyCraft.academy("vfxgraph/aeromanip_mist_vortex");
    private static final ResourceLocation MIST_FIELD = AcademyCraft.academy("vfxgraph/aeromanip_mist_field");

    private static final float RENDER_Y_LIFT = 0.15f;

    private static final float LAUNCH_NOZZLE_Y = RENDER_Y_LIFT - 0.04f;

    private static final float CRASH_NOZZLE_FROM_CENTER = 0.28f;

    private static final float CORE_ALONG = 0.06f;
    private static final float PLUME_ALONG = 0.38f;
    private static final float SMOKE_ALONG = 0.72f;
    private static final float STREAM_ALONG = 0.55f;
    private static final float PUFF_ALONG = 0.32f;

    private static final float PAD_SURFACE_EPS = 0.04f;

    private static final float PAD_BLAST_LIFE = 0.38f;

    private static final float PAD_WASH_MAX_HEIGHT = 2.5f;

    private static final int PAD_WASH_MAX_TICKS = 14;
    private static final float PAD_WASH_LIFE = 0.32f;

    private static final int ATTACH_SCAN_INTERVAL = 10;

    private static final Map<RelaySatelliteEntity, TrailBundle> EFFECTS = new IdentityHashMap<>();
    private static final Quaternionf IDENTITY_ROT = new Quaternionf();
    private static int attachScanCooldown;

    private RelaySatelliteTrailVfxClient() {
    }

    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        if (event.getEntity() instanceof RelaySatelliteEntity satellite) {
            ensureTrail(satellite);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            stopAll();
            attachScanCooldown = 0;
            return;
        }

        if (--attachScanCooldown <= 0) {
            attachScanCooldown = ATTACH_SCAN_INTERVAL;
            var player = Minecraft.getInstance().player;
            if (player != null) {
                for (var satellite : level.getEntitiesOfClass(
                        RelaySatelliteEntity.class,
                        player.getBoundingBox().inflate(256.0)
                )) {
                    ensureTrail(satellite);
                }
            }
        }

        Iterator<Map.Entry<RelaySatelliteEntity, TrailBundle>> iterator = EFFECTS.entrySet().iterator();
        ArrayList<RelaySatelliteEntity> reattach = null;
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var satellite = entry.getKey();
            var bundle = entry.getValue();
            var mode = trailMode(satellite);
            if (mode == TrailMode.NONE || satellite.isRemoved() || bundle.isStopped()) {
                bundle.stop();
                iterator.remove();
                continue;
            }
            if (bundle.mode != mode) {
                bundle.stop();
                iterator.remove();
                if (reattach == null) {
                    reattach = new ArrayList<>(2);
                }
                reattach.add(satellite);
                continue;
            }

            tickPulses(satellite, bundle);
        }
        if (reattach != null) {
            for (var satellite : reattach) {
                ensureTrail(satellite);
            }
        }
    }

    @SubscribeEvent
    public static void onLevelRender(LevelRenderEvent event) {
        if (EFFECTS.isEmpty()) {
            return;
        }
        float partialTick = event.getPartialTick();
        for (var entry : EFFECTS.entrySet()) {
            var satellite = entry.getKey();
            var bundle = entry.getValue();
            if (satellite.isRemoved() || trailMode(satellite) != bundle.mode) {
                continue;
            }
            syncContinuousAnchors(satellite, bundle, partialTick);
        }
    }

    private static void ensureTrail(RelaySatelliteEntity satellite) {
        var mode = trailMode(satellite);
        if (mode == TrailMode.NONE || EFFECTS.containsKey(satellite)) {
            return;
        }
        try {
            var bundle = mode == TrailMode.LAUNCH
                    ? spawnLaunch(satellite)
                    : spawnCrash(satellite);
            EFFECTS.put(satellite, bundle);
        } catch (RuntimeException exception) {
            AcademyCraft.getLogger().warn("Unable to spawn relay satellite trail VFX ({})", mode, exception);
        }
    }

    private static TrailBundle spawnLaunch(RelaySatelliteEntity satellite) {
        var anchors = resolveAnchors(satellite, TrailMode.LAUNCH, 1.0f);

        var core = spawnOriented(FIRE, along(anchors.nozzle, anchors.exhaust, CORE_ALONG), anchors.rotation, 2.4f);
        var plume = spawnOriented(FIRE, along(anchors.nozzle, anchors.exhaust, PLUME_ALONG), anchors.rotation, 3.2f);
        var smoke = spawnOriented(ENGINE_SMOKE, along(anchors.nozzle, anchors.exhaust, SMOKE_ALONG), anchors.rotation, 1.4f);
        var padSurface = resolvePadSurface(satellite);
        var bundle = new TrailBundle(TrailMode.LAUNCH, core, plume, smoke, padSurface);
        bindSmoke(smoke, bundle.smokeParams);
        bundle.smokeParams.size = 1.6f;
        bundle.smokeParams.alpha = 0.7f;
        try {
            firePadBlast(padSurface);
            pulseExhaust(0f, anchors, true);
        } catch (RuntimeException exception) {
            AcademyCraft.getLogger().warn("Unable to spawn relay satellite launch pulse VFX", exception);
        }
        return bundle;
    }

    private static TrailBundle spawnCrash(RelaySatelliteEntity satellite) {
        var anchors = resolveAnchors(satellite, TrailMode.CRASH, 1.0f);
        var core = spawnOriented(FIRE, along(anchors.nozzle, anchors.exhaust, CORE_ALONG), anchors.rotation, 2.2f);
        var plume = spawnOriented(FIRE, along(anchors.nozzle, anchors.exhaust, PLUME_ALONG), anchors.rotation, 3.0f);
        var smoke = spawnOriented(ENGINE_SMOKE, along(anchors.nozzle, anchors.exhaust, SMOKE_ALONG), anchors.rotation, 1.6f);
        var bundle = new TrailBundle(TrailMode.CRASH, core, plume, smoke, null);
        bindSmoke(smoke, bundle.smokeParams);
        bundle.smokeParams.size = 2.0f;
        bundle.smokeParams.alpha = 0.65f;
        pulseCrashSteam(anchors);
        return bundle;
    }

    private static void firePadBlast(Vector3f padSurface) {
        var deck = new Vector3f(padSurface.x, padSurface.y + PAD_SURFACE_EPS, padSurface.z);
        spawnTimed(MIST_RING, deck, IDENTITY_ROT, 1.2f, PAD_BLAST_LIFE);
        spawnTimed(MIST_BURST, deck, IDENTITY_ROT, 1.0f, PAD_BLAST_LIFE * 0.9f);
        spawnTimed(MIST_VORTEX, deck, IDENTITY_ROT, 0.85f, PAD_BLAST_LIFE);
        spawnTimed(MIST_FIELD, deck, IDENTITY_ROT, 0.9f, PAD_BLAST_LIFE * 1.05f);
    }

    private static Vector3f resolvePadSurface(RelaySatelliteEntity satellite) {
        Level level = satellite.level();
        double x = satellite.getX();
        double y = satellite.getY();
        double z = satellite.getZ();
        var cursor = BlockPos.containing(x, y, z).mutable();
        int minY = level.getMinBuildHeight();
        for (int i = 0; i < 12 && cursor.getY() >= minY; i++) {
            var state = level.getBlockState(cursor);
            var shape = state.getShape(level, cursor, CollisionContext.empty());
            if (!shape.isEmpty()) {
                float top = cursor.getY() + (float) shape.max(Direction.Axis.Y);
                return new Vector3f((float) x, top, (float) z);
            }
            cursor.move(Direction.DOWN);
        }
        return new Vector3f((float) x, (float) (y - 1.5), (float) z);
    }

    private static void tickPulses(RelaySatelliteEntity satellite, TrailBundle bundle) {
        if (bundle.mode == TrailMode.LAUNCH) {
            float t = Mth.clamp(satellite.getLaunchProgress(1.0f), 0f, 1f);
            if (shouldWashPad(satellite, bundle) && (bundle.ageTicks % 4) == 0) {
                var wash = new Vector3f(
                        bundle.padOrigin.x,
                        bundle.padOrigin.y + PAD_SURFACE_EPS,
                        bundle.padOrigin.z
                );
                float fade = 1f - (bundle.ageTicks / (float) PAD_WASH_MAX_TICKS);
                spawnTimed(MIST_BURST, wash, IDENTITY_ROT, 0.75f * fade, PAD_WASH_LIFE);
                spawnTimed(MIST_RING, wash, IDENTITY_ROT, 0.65f * fade, PAD_WASH_LIFE);
            }

            int interval = t < 0.18f ? 5 : (t < 0.55f ? 7 : 9);
            bundle.steamPulseTicks++;
            if (bundle.steamPulseTicks >= interval) {
                bundle.steamPulseTicks = 0;
                pulseExhaust(t, resolveAnchors(satellite, TrailMode.LAUNCH, 1.0f), true);
            }
        } else {
            bundle.steamPulseTicks++;
            if (bundle.steamPulseTicks >= 5) {
                bundle.steamPulseTicks = 0;
                pulseCrashSteam(resolveAnchors(satellite, TrailMode.CRASH, 1.0f));
            }
        }
        bundle.ageTicks++;
    }

    private static boolean shouldWashPad(RelaySatelliteEntity satellite, TrailBundle bundle) {
        if (bundle.padOrigin == null || bundle.ageTicks >= PAD_WASH_MAX_TICKS) {
            return false;
        }
        float height = (float) (satellite.getY() - bundle.padOrigin.y);
        return height < PAD_WASH_MAX_HEIGHT;
    }

    private static void syncContinuousAnchors(
            RelaySatelliteEntity satellite,
            TrailBundle bundle,
            float partialTick
    ) {
        var anchors = resolveAnchors(satellite, bundle.mode, partialTick);
        float t = bundle.mode == TrailMode.LAUNCH
                ? Mth.clamp(satellite.getLaunchProgress(partialTick), 0f, 1f)
                : 0.5f;
        float coreScale = bundle.mode == TrailMode.LAUNCH ? Mth.lerp(t, 2.6f, 1.1f) : 2.2f;
        float plumeScale = bundle.mode == TrailMode.LAUNCH ? Mth.lerp(t, 3.4f, 1.4f) : 3.0f;
        float smokeSize = bundle.mode == TrailMode.LAUNCH ? Mth.lerp(t, 1.9f, 1.15f) : 2.2f;
        float smokeAlpha = bundle.mode == TrailMode.LAUNCH ? Mth.lerp(t, 0.78f, 0.28f) : 0.6f;
        float plumeAlong = bundle.mode == TrailMode.LAUNCH ? Mth.lerp(t, PLUME_ALONG, PLUME_ALONG + 0.35f) : PLUME_ALONG;
        float smokeAlong = bundle.mode == TrailMode.LAUNCH ? Mth.lerp(t, SMOKE_ALONG, SMOKE_ALONG + 0.55f) : SMOKE_ALONG;

        bundle.coreFire.setScale(coreScale);
        bundle.coreFire.setRotation(anchors.rotation);
        bundle.coreFire.setPosition(along(anchors.nozzle, anchors.exhaust, CORE_ALONG));

        bundle.plumeFire.setScale(plumeScale);
        bundle.plumeFire.setRotation(anchors.rotation);
        bundle.plumeFire.setPosition(along(anchors.nozzle, anchors.exhaust, plumeAlong));

        bundle.engineSmoke.setRotation(anchors.rotation);
        bundle.engineSmoke.setPosition(along(anchors.nozzle, anchors.exhaust, smokeAlong));
        bundle.smokeParams.size = smokeSize;
        bundle.smokeParams.alpha = smokeAlpha;
        bundle.smokeParams.frame = satellite.tickCount & 3;
    }

    private static void pulseExhaust(float t, Anchors anchors, boolean includeExtras) {
        float streamScale = Mth.lerp(t, 1.05f, 0.42f);
        float puffScale = Mth.lerp(t, 0.8f, 0.32f);
        float streamAlong = Mth.lerp(t, STREAM_ALONG, STREAM_ALONG + 0.45f);
        spawnTimed(MIST_STREAM, along(anchors.nozzle, anchors.exhaust, streamAlong), anchors.rotation, streamScale, 0.75f);
        if (includeExtras && t < 0.65f) {
            spawnTimed(MIST_BURST, along(anchors.nozzle, anchors.exhaust, PUFF_ALONG), anchors.rotation, puffScale, 0.7f);
        }
        if (includeExtras && t < 0.12f) {
            spawnTimed(MIST_RING, along(anchors.nozzle, anchors.exhaust, 0.2f), anchors.rotation, 0.55f, 0.55f);
        }
    }

    private static void pulseCrashSteam(Anchors anchors) {
        spawnTimed(MIST_STREAM, along(anchors.nozzle, anchors.exhaust, STREAM_ALONG + 0.35f), anchors.rotation, 1.0f, 0.75f);
        spawnTimed(MIST_BURST, along(anchors.nozzle, anchors.exhaust, PUFF_ALONG), anchors.rotation, 0.75f, 0.65f);
    }

    private static Anchors resolveAnchors(RelaySatelliteEntity satellite, TrailMode mode, float partialTick) {
        Vec3 pos = satellite.getPosition(partialTick);
        Vec3 motion = satellite.getDeltaMovement();
        if (mode == TrailMode.LAUNCH) {
            Vec3 exhaust = motion.lengthSqr() > 1.0e-6
                    ? motion.normalize().scale(-1.0)
                    : new Vec3(0.0, -1.0, 0.0);
            var nozzle = new Vector3f(
                    (float) (pos.x + exhaust.x * 0.08),
                    (float) (pos.y + LAUNCH_NOZZLE_Y + exhaust.y * 0.08),
                    (float) (pos.z + exhaust.z * 0.08)
            );
            return new Anchors(nozzle, exhaust, orientedAlong(exhaust));
        }

        Vec3 exhaust = motion.lengthSqr() > 1.0e-8
                ? motion.normalize().scale(-1.0)
                : new Vec3(0.0, -1.0, 0.0);
        double centerY = pos.y + satellite.getBbHeight() * 0.5;
        var nozzle = new Vector3f(
                (float) (pos.x + exhaust.x * CRASH_NOZZLE_FROM_CENTER),
                (float) (centerY + exhaust.y * CRASH_NOZZLE_FROM_CENTER),
                (float) (pos.z + exhaust.z * CRASH_NOZZLE_FROM_CENTER)
        );
        return new Anchors(nozzle, exhaust, orientedAlong(exhaust));
    }

    private static Vector3f along(Vector3f nozzle, Vec3 exhaust, float distance) {
        return new Vector3f(
                nozzle.x + (float) exhaust.x * distance,
                nozzle.y + (float) exhaust.y * distance,
                nozzle.z + (float) exhaust.z * distance
        );
    }

    private static void bindSmoke(ActiveEffect smoke, SmokeParams params) {
        smoke.bind("smoke_size", () -> Value.of(params.size));
        smoke.bind("smoke_alpha", () -> Value.of(params.alpha));
        smoke.bind("smoke_frame", () -> Value.of((float) params.frame));
    }

    private static ActiveEffect spawnOriented(ResourceLocation asset, Vector3f pos, Quaternionf rotation, float scale) {
        var effect = VfxGraphManager.INSTANCE.spawn(asset, pos);
        effect.setScale(scale);
        effect.setAlwaysVisible(true);
        effect.setMinimumFarPlane(2048f);
        effect.setRotation(rotation);
        return effect;
    }

    private static void spawnTimed(ResourceLocation asset, Vector3f pos, Quaternionf rotation,
            float scale, float lifetimeSeconds) {
        var effect = VfxGraphManager.INSTANCE.spawn(asset, pos);
        effect.setScale(scale);
        effect.setAlwaysVisible(true);
        effect.setMinimumFarPlane(2048f);
        effect.setRotation(rotation);
        effect.setLifetimeSeconds(lifetimeSeconds);
    }

    private static TrailMode trailMode(RelaySatelliteEntity satellite) {
        if (satellite.isCrashing()) {
            return TrailMode.CRASH;
        }
        if (satellite.isLaunching()) {
            return TrailMode.LAUNCH;
        }
        return TrailMode.NONE;
    }

    private static Quaternionf orientedAlong(Vec3 direction) {
        var forward = new Vector3f((float) direction.x, (float) direction.y, (float) direction.z);
        if (forward.lengthSquared() < 1.0e-6f) {
            forward.set(0f, -1f, 0f);
        }
        forward.normalize();
        return new Quaternionf().rotationTo(new Vector3f(0f, 1f, 0f), forward);
    }

    private static void stopAll() {
        for (var bundle : EFFECTS.values()) {
            bundle.stop();
        }
        EFFECTS.clear();
    }

    private enum TrailMode {
        NONE,
        LAUNCH,
        CRASH
    }

    private record Anchors(Vector3f nozzle, Vec3 exhaust, Quaternionf rotation) {
    }

    private static final class SmokeParams {
        private float size = 1f;
        private float alpha = 1f;
        private int frame;
    }

    private static final class TrailBundle {
        private final TrailMode mode;
        private final ActiveEffect coreFire;
        private final ActiveEffect plumeFire;
        private final ActiveEffect engineSmoke;
        private final @Nullable Vector3f padOrigin;
        private final SmokeParams smokeParams = new SmokeParams();
        private int steamPulseTicks;
        private int ageTicks;

        private TrailBundle(TrailMode mode, ActiveEffect coreFire, ActiveEffect plumeFire,
                ActiveEffect engineSmoke, @Nullable Vector3f padOrigin) {
            this.mode = mode;
            this.coreFire = coreFire;
            this.plumeFire = plumeFire;
            this.engineSmoke = engineSmoke;
            this.padOrigin = padOrigin;
        }

        private boolean isStopped() {
            return coreFire.isStopped() || plumeFire.isStopped() || engineSmoke.isStopped();
        }

        private void stop() {
            coreFire.stop();
            plumeFire.stop();
            engineSmoke.stop();
        }
    }
}
