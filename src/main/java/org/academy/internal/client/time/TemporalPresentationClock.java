package org.academy.internal.client.time;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.time.TemporalPlayerImmunity;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Monotonic, frame-integrated presentation clocks for player animations and world-space VFX.
 *
 * <p>Combining {@code level.getGameTime() + partialTick} or {@code entity.tickCount + partialTick}
 * causes sawtooth jitter whenever the temporal control system pauses, slows, or accelerates ticks
 * while render-frame {@code partialTick} continues cycling {@code 0..1}. Integrating real frame
 * delta multiplied by the authoritative temporal rate eliminates jitter under time-stop (0x),
 * slow-motion, and time-acceleration, while allowing time-immune players to animate at full 1.0x.</p>
 *
 * <p>All mutable state in this class is owned exclusively by the Minecraft client render thread.</p>
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class TemporalPresentationClock {
    private static final double TICKS_PER_SECOND = 20.0D;
    private static final double MAX_FRAME_DT_SECONDS = 0.10D;

    private static final Map<Entity, EntityClock> ENTITY_CLOCKS = new IdentityHashMap<>();
    private static @Nullable ClientLevel trackedLevel;
    private static long currentFrameNanos = Long.MIN_VALUE;
    private static long currentFrameId;

    private TemporalPresentationClock() {
    }

    /** Pure integration step for unit tests and runtime callers. */
    public static double advanceTicks(double currentTicks, double dtSeconds, double rate, boolean paused) {
        if (paused || !Double.isFinite(dtSeconds) || dtSeconds <= 0.0D
                || !Double.isFinite(rate) || rate <= 0.0D) {
            return currentTicks;
        }
        double clampedDt = Math.min(dtSeconds, MAX_FRAME_DT_SECONDS);
        return currentTicks + clampedDt * TICKS_PER_SECOND * rate;
    }

    /** Pure rate resolution for an entity with explicit freeze precedence. */
    public static double resolveEntityRate(
            boolean timeImmune,
            boolean held,
            double academyScale,
            boolean vanillaFrozen
    ) {
        if (timeImmune) return 1.0D;
        if (held || vanillaFrozen) return 0.0D;
        if (!Double.isFinite(academyScale) || academyScale <= 0.0D) return 0.0D;
        return academyScale;
    }

    /** Pure rate resolution for world-space effects with explicit vanilla freeze precedence. */
    public static double resolveSpatialRate(
            double spatialScale,
            boolean vanillaRunsNormally,
            boolean paused
    ) {
        if (paused || !vanillaRunsNormally) return 0.0D;
        if (!Double.isFinite(spatialScale) || spatialScale <= 0.0D) return 0.0D;
        return spatialScale;
    }

    /** Returns true when this entity is a player exempt from world time dilation/stop. */
    public static boolean isTimeImmunePlayer(@Nullable Entity entity) {
        if (!(entity instanceof Player player)) return false;
        if (TemporalPlayerImmunity.isAutomatic(player)) return true;
        return TemporalClientRuntime.isImmune(player)
                && TemporalClientRuntime.effectivePlayerScale(player.getUUID()) == 1.0D;
    }

    /** Authoritative visual rate for an entity's animations (1.0 for immune players). */
    public static double effectiveEntityRate(@Nullable Entity entity) {
        if (entity == null) return 1.0D;
        var level = Minecraft.getInstance().level;
        boolean vanillaFrozen = level != null
                && !level.tickRateManager().runsNormally()
                && level.tickRateManager().isEntityFrozen(entity);
        if (entity instanceof Player player) {
            boolean immune = isTimeImmunePlayer(player);
            boolean held = TemporalEntityPresentation.hold(player);
            double scale = TemporalClientRuntime.effectivePlayerScale(player.getUUID());
            return resolveEntityRate(immune, held, scale, vanillaFrozen);
        }
        boolean held = TemporalEntityPresentation.hold(entity);
        double scale = TemporalEntityPresentation.visualScale(entity);
        return resolveEntityRate(false, held, scale, vanillaFrozen);
    }

    /** Authoritative visual rate for world-space effects (e.g. DirStrike ground wave, sonic rings). */
    public static double effectiveSpatialRate(
            @Nullable ClientLevel level,
            int visualChannel,
            double x,
            double y,
            double z
    ) {
        if (level == null) return 0.0D;
        boolean paused = Minecraft.getInstance().isPaused();
        boolean runsNormally = level.tickRateManager().runsNormally();
        double spatial = TemporalSpatialPresentation.scale(level, visualChannel, x, y, z);
        return resolveSpatialRate(spatial, runsNormally, paused);
    }

    /**
     * Smooth, monotonic animation clock (in ticks, starting near 0.0 per entity) for the given entity.
     * Multiple calls within the same render frame return the exact same value.
     */
    public static double sampleEntityTicks(@Nullable Entity entity) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level != trackedLevel) {
            reset(level);
        }
        if (entity == null) return 0.0D;

        long frameNanos = currentFrameNanos != Long.MIN_VALUE ? currentFrameNanos : System.nanoTime();
        long frameId = currentFrameId;
        boolean paused = mc.isPaused();
        var clock = ENTITY_CLOCKS.computeIfAbsent(
                entity,
                e -> new EntityClock(0.0D, frameNanos, frameId, effectiveEntityRate(e))
        );
        if (clock.lastFrameId != frameId) {
            stepClock(entity, clock, frameNanos, frameId, paused);
        }
        return clock.ticks;
    }

    /**
     * Returns a real-time frame delta (seconds) computed monotonically from wall time,
     * zero while paused, clamped to prevent huge jumps after lag spikes.
     */
    public static double sampleRealDeltaSeconds(long previousNanos, long currentNanos, boolean paused) {
        if (paused || previousNanos == Long.MIN_VALUE || currentNanos <= previousNanos) return 0.0D;
        return Math.min((currentNanos - previousNanos) * 1.0e-9D, MAX_FRAME_DT_SECONDS);
    }

    /**
     * Computes smooth spatial tick advance for a caller-maintained {@code lastNanos} cursor.
     */
    public static double spatialDeltaTicks(
            @Nullable ClientLevel level,
            int visualChannel,
            double x,
            double y,
            double z,
            double realDtSeconds
    ) {
        boolean paused = Minecraft.getInstance().isPaused();
        double rate = effectiveSpatialRate(level, visualChannel, x, y, z);
        return advanceTicks(0.0D, realDtSeconds, rate, paused);
    }

    /** Shared client-thread frame timestamp for callers coordinating per-frame integration. */
    public static long frameNanos() {
        return currentFrameNanos != Long.MIN_VALUE ? currentFrameNanos : System.nanoTime();
    }

    @SubscribeEvent
    public static void onRenderFramePre(RenderFrameEvent.Pre ignored) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level != trackedLevel) {
            reset(level);
        }
        long nowNanos = System.nanoTime();
        currentFrameNanos = nowNanos;
        currentFrameId++;
        if (level == null || ENTITY_CLOCKS.isEmpty()) return;

        boolean paused = mc.isPaused();
        var iterator = ENTITY_CLOCKS.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var entity = entry.getKey();
            if (entity.isRemoved() || entity.level() != level) {
                iterator.remove();
                continue;
            }
            stepClock(entity, entry.getValue(), nowNanos, currentFrameId, paused);
        }
    }

    private static void stepClock(
            Entity entity,
            EntityClock clock,
            long nowNanos,
            long frameId,
            boolean paused
    ) {
        double nextRate = effectiveEntityRate(entity);
        long deltaNanos = nowNanos - clock.lastNanos;
        if (deltaNanos > 0L) {
            // Integrate the elapsed interval using the rate active at the start of the interval.
            clock.ticks = advanceTicks(clock.ticks, deltaNanos * 1.0e-9D, clock.lastRate, paused);
        }
        clock.lastNanos = nowNanos;
        clock.lastFrameId = frameId;
        clock.lastRate = nextRate;
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ClientLevel) {
            ENTITY_CLOCKS.remove(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel level) {
            if (level == trackedLevel) {
                reset(null);
            } else {
                ENTITY_CLOCKS.keySet().removeIf(e -> e.level() == level);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut ignored) {
        reset(null);
    }

    private static void reset(@Nullable ClientLevel next) {
        ENTITY_CLOCKS.clear();
        trackedLevel = next;
        currentFrameNanos = Long.MIN_VALUE;
    }

    private static final class EntityClock {
        double ticks;
        long lastNanos;
        long lastFrameId;
        double lastRate;

        EntityClock(double initialTicks, long initialNanos, long initialFrameId, double initialRate) {
            this.ticks = initialTicks;
            this.lastNanos = initialNanos;
            this.lastFrameId = initialFrameId;
            this.lastRate = initialRate;
        }
    }
}
