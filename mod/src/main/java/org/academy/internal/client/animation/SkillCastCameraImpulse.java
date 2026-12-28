package org.academy.internal.client.animation;

import org.academy.api.client.animation.MotionCurves;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.internal.client.time.TemporalPresentationClock;

@EventBusSubscriber(Dist.CLIENT)
public final class SkillCastCameraImpulse {
    private static final float MAX_PITCH_DEG = 2.4f;
    private static final float MAX_ROLL_DEG = 1.8f;
    private static final float MAX_SUBSTEP_SEC = 0.015f;
    private static final float MAX_FRAME_ACTOR_SEC = 0.20f;

    private static boolean dualFirstPersonArmsEnabled = true;
    private static boolean cameraMicroImpulseEnabled = true;
    private static float cameraImpulseScale = 1.0f;

    private static final MotionCurves.DampedSpring PITCH_SPRING = new MotionCurves.DampedSpring();
    private static final MotionCurves.DampedSpring ROLL_SPRING = new MotionCurves.DampedSpring();
    private static double lastPlayerTicks = Double.NaN;
    private static int trackedPlayerId = Integer.MIN_VALUE;

    private SkillCastCameraImpulse() {
    }

    public static boolean isDualFirstPersonArmsEnabled() {
        return dualFirstPersonArmsEnabled;
    }

    public static void setDualFirstPersonArmsEnabled(boolean enabled) {
        dualFirstPersonArmsEnabled = enabled;
    }

    public static boolean isCameraMicroImpulseEnabled() {
        return cameraMicroImpulseEnabled;
    }

    public static void setCameraMicroImpulseEnabled(boolean enabled) {
        cameraMicroImpulseEnabled = enabled;
        if (!enabled) reset();
    }

    public static float cameraImpulseScale() {
        return cameraImpulseScale;
    }

    public static void setCameraImpulseScale(float scale) {
        cameraImpulseScale = Math.clamp(Float.isFinite(scale) ? scale : 1.0f, 0.0f, 1.0f);
    }

    public static void addImpulse(float pitchVelocityDeg, float rollVelocityDeg, float strength) {
        if (!cameraMicroImpulseEnabled || cameraImpulseScale <= 0.001f) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.isPaused() || TemporalPresentationClock.effectiveEntityRate(player) <= 0.0D) {
            return;
        }
        float gain = Math.clamp(strength, 0.0f, 1.0f) * cameraImpulseScale;
        if (gain <= 0.001f) return;
        PITCH_SPRING.impulse(pitchVelocityDeg * gain);
        ROLL_SPRING.impulse(rollVelocityDeg * gain);
    }

    public static Offset sample() {
        if (!cameraMicroImpulseEnabled || cameraImpulseScale <= 0.001f) {
            return Offset.ZERO;
        }
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || !mc.options.getCameraType().isFirstPerson()) {
            reset();
            return Offset.ZERO;
        }
        double nowTicks = TemporalPresentationClock.sampleEntityTicks(player);
        if (player.getId() != trackedPlayerId || Double.isNaN(lastPlayerTicks) || nowTicks < lastPlayerTicks) {
            trackedPlayerId = player.getId();
            lastPlayerTicks = nowTicks;
            return Offset.ZERO;
        }
        float dtSec = (float) Math.min((nowTicks - lastPlayerTicks) / 20.0D, MAX_FRAME_ACTOR_SEC);
        lastPlayerTicks = nowTicks;

        float pitch = PITCH_SPRING.value();
        float roll = ROLL_SPRING.value();
        if (dtSec > 0.0f) {
            int substeps = Math.max(1, Mth.ceil(dtSec / MAX_SUBSTEP_SEC));
            float h = dtSec / substeps;
            for (int i = 0; i < substeps; i++) {
                pitch = PITCH_SPRING.step(0.0f, h, 190.0f, 22.0f, MAX_PITCH_DEG);
                roll = ROLL_SPRING.step(0.0f, h, 175.0f, 21.0f, MAX_ROLL_DEG);
            }
        }
        if (Math.abs(pitch) < 1e-3f && Math.abs(roll) < 1e-3f) {
            return Offset.ZERO;
        }
        return new Offset(pitch, roll);
    }

    public static void reset() {
        PITCH_SPRING.reset();
        ROLL_SPRING.reset();
        lastPlayerTicks = Double.NaN;
        trackedPlayerId = Integer.MIN_VALUE;
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel) {
            reset();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut ignored) {
        reset();
    }

    public record Offset(float pitchDeg, float rollDeg) {
        public static final Offset ZERO = new Offset(0.0f, 0.0f);

        public boolean isZero() {
            return pitchDeg == 0.0f && rollDeg == 0.0f;
        }
    }
}
